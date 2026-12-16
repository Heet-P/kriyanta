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
import kotlinx.coroutines.launch

/**
 * Reject, and the inline reply to a question, from the run notifications. (Approve goes through
 * NotificationTrampoline because it must open WhatsApp, which a receiver may not do.)
 */
class ApprovalReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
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
        val controller = RunNotifier.controllerFor(runId)
        if (controller == null) {
            Log.w(TAG, "Run $runId is gone or finished")
            RunNotifier.clearPrompt(context, runId)
            return
        }
        RunNotifier.watch(controller)
        // A run resumed after a process restart passes through RUNNING first; the engine ignores actions until it waits again.
        when (intent.action) {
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

    companion object {
        private const val TAG = "KriyantaApproval"
        const val ACTION_REJECT = "com.naanstop.kriyanta.action.REJECT"
        const val ACTION_ANSWER = "com.naanstop.kriyanta.action.ANSWER"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
