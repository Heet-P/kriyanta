package com.naanstop.kriyanta.integrations

import android.content.Context
import android.content.Intent
import android.util.Log
import com.naanstop.kriyanta.core.RunState

/**
 * "Approve & send" and "Review" on a run notification open MainActivity (an activity start is allowed from a
 * notification tap; a receiver may not open WhatsApp). MainActivity calls [handle] from onCreate and onNewIntent:
 *
 *     NotificationTrampoline.handle(this, intent)?.let { runId -> navigate to the Run screen for runId }
 *
 * Approve: controller.approve(step) → the engine runs message.send → AndroidEffects.deliver opens WhatsApp
 * (in front of Kriyanta, which is then resumed, so the start is allowed).
 */
object NotificationTrampoline {
    private const val TAG = "KriyantaTrampoline"

    /** Returns the run id to show, or null when the intent is not from a run notification. */
    fun handle(context: Context, intent: Intent?): String? {
        intent ?: return null
        val action = intent.getStringExtra(RunNotifier.EXTRA_ACTION) ?: return null
        if (DebugTriggers.enabled && action.startsWith("debug_")) { intent.removeExtra(RunNotifier.EXTRA_ACTION); debug(context, action, intent); return null }
        val runId = intent.getStringExtra(RunNotifier.EXTRA_RUN_ID) ?: return null
        // Consume, so a configuration change / back-navigation does not approve twice.
        intent.removeExtra(RunNotifier.EXTRA_ACTION)
        if (action == RunNotifier.ACTION_APPROVE) {
            val stepId = intent.getStringExtra(RunNotifier.EXTRA_STEP_ID) ?: return runId
            RunNotifier.clearPrompt(context, runId)
            val controller = runCatching { RunNotifier.controllerFor(runId) }.getOrNull()
            if (controller == null) {
                Log.w(TAG, "Run $runId is gone or finished; nothing to approve")
                return runId
            }
            RunNotifier.watch(controller)
            // Usually immediate; after a process restart the resumed run first has to reach the approval again.
            RunNotifier.whenState(controller, RunState.WAITING_FOR_APPROVAL) { controller.approve(stepId) }
        }
        return runId
    }

    /**
     * Debug builds, from a PC:
     *   adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.action debug_simulate \
     *     --es kriyanta.sender "Priya Nair" --es kriyanta.text "3 black tshirt bhej dijiye" --es kriyanta.phone "+919876543210"
     *     → a simulated WhatsApp notification WITH a Reply action (tests the reply path; nothing reaches WhatsApp)
     *   adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.action debug_share \
     *     --es kriyanta.run_id <run> [--es kriyanta.jid <chat id>]
     *     → opens WhatsApp's send screen for that run's PDF (nothing is sent until you press send)
     */
    private fun debug(context: Context, action: String, intent: Intent) {
        when (action) {
            "debug_simulate" -> DebugTriggers.simulateWhatsApp(
                context, intent.getStringExtra("kriyanta.sender") ?: "Priya Nair",
                intent.getStringExtra("kriyanta.text") ?: "3 black tshirt bhej dijiye", intent.getStringExtra("kriyanta.phone"),
            )
            "debug_share" -> {
                val runId = intent.getStringExtra(RunNotifier.EXTRA_RUN_ID)
                val draft = runCatching { com.naanstop.kriyanta.AppGraph.world.drafts().lastOrNull { it.runId == runId } }.getOrNull()
                val jid = intent.getStringExtra("kriyanta.jid") ?: WhatsAppShare.targetJid(draft?.to, runId, null)
                val uri = draft?.attachmentPath?.let { WhatsAppShare.shareableUri(context, it) }
                Log.i(TAG, "debug_share $runId jid=${jid?.substringAfter('@')} pdf=${uri != null}")
                context.startActivity(WhatsAppShare.intent(context, jid, "Invoice (test)", uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
