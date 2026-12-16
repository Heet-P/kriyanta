package com.naanstop.kriyanta.integrations

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.naanstop.kriyanta.core.RunState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/**
 * Reject, the inline reply to a question, and Approve when the confirmation goes out as a WhatsApp reply (nothing has
 * to open). Approve that has to open WhatsApp goes through NotificationTrampoline instead: a receiver may not start it.
 */
class ApprovalReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DebugTriggers.ACTION_SIMULATED_REPLY) { DebugTriggers.onSimulatedReply(context, intent); return }
        if (intent.action == ACTION_PROCESS || intent.action == ACTION_MUTE_SENDER) { onMaybe(context.applicationContext, intent); return }
        val runId = intent.getStringExtra(RunNotifier.EXTRA_RUN_ID) ?: return
        val pending = goAsync()
        scope.launch {
            try {
                handle(context.applicationContext, intent, runId)
            } catch (e: Exception) {
                Log.w(TAG, "Action ${intent.action} failed for $runId", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(context: Context, intent: Intent, runId: String) {
        when (intent.action) {
            ACTION_NOT_ORDER -> { RunNotifier.notAnOrder(context, runId); return }
            ACTION_MUTE_RUN -> {
                val sender = runCatching { com.naanstop.kriyanta.AppGraph.runs.load(runId) }.getOrNull()
                    ?.let { WhatsAppParser.parsePayload(it.trigger.payload).first }
                if (sender != null) ChatMutes.mute(sender, ReplyRoutes.conversationJid(runId))
                RunNotifier.cancelQuietly(runId, "Not an order: you chose to ignore ${sender ?: "this chat"}", context)
                return
            }
        }
        val controller = RunNotifier.controllerFor(runId)
        if (controller == null) {
            Log.w(TAG, "Run $runId is gone or finished")
            RunNotifier.clearPrompt(context, runId)
            return
        }
        RunNotifier.watch(controller)
        // A run resumed after a process restart passes through RUNNING first; the engine ignores actions until it waits again.
        when (intent.action) {
            ACTION_APPROVE -> {
                val stepId = intent.getStringExtra(RunNotifier.EXTRA_STEP_ID) ?: return
                RunNotifier.clearPrompt(context, runId)
                if (!RunNotifier.awaitState(controller, RunState.WAITING_FOR_APPROVAL, timeoutMs = 4_000)) return
                controller.approve(stepId)
                // Keep the receiver (and so the process) alive while the reply goes out; goAsync allows ~10 s.
                withTimeoutOrNull(5_000) { controller.run.first { OrderDetection.isFinished(it.state) } }
            }
            ACTION_REJECT -> {
                val stepId = intent.getStringExtra(RunNotifier.EXTRA_STEP_ID) ?: return
                RunNotifier.clearPrompt(context, runId)
                if (RunNotifier.awaitState(controller, RunState.WAITING_FOR_APPROVAL)) controller.reject(stepId)
            }
            ACTION_ANSWER -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(RunNotifier.KEY_ANSWER)?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                RunNotifier.acknowledge(context, runId, text)
                if (RunNotifier.awaitState(controller, RunState.WAITING_FOR_INPUT)) controller.answer(text)
            }
        }
    }

    /** "Process" / "Ignore chat" on a "Possible order" notification. */
    private fun onMaybe(context: Context, intent: Intent) {
        val sender = intent.getStringExtra(EXTRA_SENDER) ?: return
        val jid = intent.getStringExtra(EXTRA_JID)
        RunNotifier.clearMaybe(context, sender)
        if (intent.action == ACTION_MUTE_SENDER) { ChatMutes.mute(sender, jid); return }
        val text = intent.getStringExtra(EXTRA_TEXT) ?: return
        val msg = IncomingMessage(sender, text, intent.getLongExtra(EXTRA_AT, System.currentTimeMillis()), intent.getStringExtra(EXTRA_PHONE))
        OrderInbox.process(msg, jid)
    }

    companion object {
        private const val TAG = "KriyantaApproval"
        const val ACTION_APPROVE = "com.naanstop.kriyanta.action.APPROVE"
        const val ACTION_NOT_ORDER = "com.naanstop.kriyanta.action.NOT_ORDER"
        const val ACTION_MUTE_RUN = "com.naanstop.kriyanta.action.MUTE_RUN"
        const val ACTION_PROCESS = "com.naanstop.kriyanta.action.PROCESS"
        const val ACTION_MUTE_SENDER = "com.naanstop.kriyanta.action.MUTE_SENDER"
        const val EXTRA_SENDER = "kriyanta.sender"
        const val EXTRA_TEXT = "kriyanta.text"
        const val EXTRA_AT = "kriyanta.at"
        const val EXTRA_PHONE = "kriyanta.phone"
        const val EXTRA_JID = "kriyanta.jid"
        const val ACTION_REJECT = "com.naanstop.kriyanta.action.REJECT"
        const val ACTION_ANSWER = "com.naanstop.kriyanta.action.ANSWER"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
