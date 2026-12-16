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
}
