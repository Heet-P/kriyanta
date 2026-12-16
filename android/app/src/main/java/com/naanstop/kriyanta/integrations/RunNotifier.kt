package com.naanstop.kriyanta.integrations

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.MainActivity
import com.naanstop.kriyanta.R
import com.naanstop.kriyanta.core.ActionId
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunController
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns a run's StateFlow into notifications:
 *  - progress   "Preparing Priya's order…"                       (channel "activity", silent)
 *  - approval   "Ready: ₹1,497 · INV-0002 for Priya Nair"         (channel "orders", heads-up) Approve & send / Review / Reject
 *  - question   "How many hoodies did Arjun order?"               (channel "orders", heads-up) inline RemoteInput reply
 *  - summary    "Sent: ₹1,497 · INV-0002 to Priya Nair"           (channel "activity")
 * AndroidEffects attaches it at app start; call [watch] for any run you start (the WhatsApp watcher already does).
 */
object RunNotifier {
    private const val TAG = "KriyantaNotifier"
    const val CHANNEL_ORDERS = "orders"
    const val CHANNEL_ACTIVITY = "activity"
    const val CHANNEL_DEBUG = "debug_whatsapp"
    const val CHANNEL_MAYBE = "possible_orders"

    // Trampoline / receiver contract.
    const val EXTRA_ACTION = "kriyanta.action"
    const val EXTRA_RUN_ID = "kriyanta.run_id"
    const val EXTRA_STEP_ID = "kriyanta.step_id"
    const val ACTION_APPROVE = "approve"
    const val ACTION_REVIEW = "review"
    const val KEY_ANSWER = "kriyanta.answer"
    private const val EXTRA_PROMPT_KEY = "kriyanta.prompt_key"

    private val NAVY = 0xFF0B1830.toInt()

    @Volatile private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<String, Job>()

    /** Creates the channels. Idempotent; AndroidEffects calls it, so KriyantaApp needs nothing extra. */
    fun attach(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        ReplyRoutes.init(ctx)
        ChatMutes.init(ctx)
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ORDERS, "Orders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "An order is ready to approve, or Kriyanta needs one answer"
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ACTIVITY, "Kriyanta activity", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress and finished runs"
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_MAYBE, "Possible orders", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "WhatsApp messages that might be orders. Nothing runs until you tap Process."
                },
            )
        }
    }

    /**
     * Follows the run until it finishes, posting notifications as its state changes. Calling it again for the same
     * run is a no-op, unless [alert] is true: then the current prompt is shown again as a heads-up.
     */
    fun watch(controller: RunController, alert: Boolean = false) {
        val ctx = app ?: run { Log.w(TAG, "RunNotifier.watch before attach(); no notifications"); return }
        val runId = controller.runId
        if (!alert && jobs[runId]?.isActive == true) return
        jobs.remove(runId)?.cancel()
        // Prompts alert only once per posting; to buzz again the old one has to go first.
        if (alert) clearPrompt(ctx, runId)
        jobs[runId] = scope.launch {
            var lastKey: String? = null
            controller.run.first { run ->
                val key = signature(run)
                if (key != lastKey) {
                    lastKey = key
                    runCatching { post(ctx, run) }.onFailure { Log.w(TAG, "Notification failed for $runId", it) }
                }
                OrderDetection.isFinished(run.state)
            }
            jobs.remove(runId)
            recordDelivery(runId)
        }
    }

    /** Live controller, or the run resumed from its checkpoint if the process was restarted since. */
    fun controllerFor(runId: String): RunController? {
        AppGraph.engine.controller(runId)?.let { return it }
        val run = AppGraph.runs.load(runId) ?: return null
        if (OrderDetection.isFinished(run.state)) return null
        val wf = AppGraph.workflows.versions(run.workflowId).firstOrNull { it.version == run.workflowVersion }
            ?: AppGraph.workflows.get(run.workflowId) ?: return null
        return AppGraph.engine.resume(runId, wf)
    }

    /**
     * Suspends until the run is in [state] (at once if it already is). A run resumed after a process restart passes
     * through RUNNING first, and the engine ignores approve/reject/answer until it is waiting again.
     * False if the run finished or [timeoutMs] passed first.
     */
    suspend fun awaitState(controller: RunController, state: RunState, timeoutMs: Long = 20_000): Boolean =
        withTimeoutOrNull(timeoutMs) { controller.run.first { it.state == state || OrderDetection.isFinished(it.state) } }?.state == state

    /** [awaitState], then [action], in the notifier's scope (for callers on the main thread). */
    fun whenState(controller: RunController, state: RunState, action: () -> Unit) {
        scope.launch {
            if (awaitState(controller, state)) action() else Log.w(TAG, "Run ${controller.runId} never reached $state")
        }
    }

    /**
     * After a process restart, picks up runs that were still going (or waiting) and shows their notifications again.
     * The engine's resume() returns the live controller when there is one, so calling this twice is harmless.
     */
    fun resumeUnfinished(maxAgeMs: Long = 24 * 3600_000L) {
        // First clear runs an older, looser detector started for messages that are not orders.
        runCatching { OrderInbox.cleanupJunk() }.onFailure { Log.w(TAG, "Cleanup failed", it) }
        val now = System.currentTimeMillis()
        val open = runCatching { AppGraph.runs.all() }.getOrDefault(emptyList())
            .filter { !OrderDetection.isFinished(it.state) && now - it.startedAt in 0..maxAgeMs }
        for (run in open) {
            val controller = runCatching { controllerFor(run.id) }.getOrNull()
            if (controller != null) watch(controller) else Log.w(TAG, "Could not resume ${run.id}")
        }
    }

    fun progressId(runId: String) = (runId.hashCode() and 0x3FFFFFFF) * 2
    fun promptId(runId: String) = progressId(runId) + 1

    /** Removes the Approve / question prompt (after the user acted on it). */
    fun clearPrompt(context: Context, runId: String) = NotificationManagerCompat.from(context).cancel(promptId(runId))

    /** Shown at once after an inline reply, so the RemoteInput spinner stops. */
    fun acknowledge(context: Context, runId: String, text: String) {
        clearPrompt(context, runId)
        notify(context, progressId(runId), base(context, CHANNEL_ACTIVITY, runId)
            .setContentTitle("Got it: “$text”")
            .setContentText("Finishing the run…")
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .build())
    }

    private fun signature(run: Run): String {
        val waiting = run.steps.values.firstOrNull { it.state == StepState.WAITING_APPROVAL }?.stepId
        val running = run.steps.values.firstOrNull { it.state == StepState.RUNNING }?.stepId
        return listOf(run.state, waiting, run.clarification?.id, run.clarification?.question, running).joinToString("|")
    }

    private fun post(ctx: Context, run: Run) {
        val wf = runCatching { AppGraph.workflows.versions(run.workflowId).firstOrNull { it.version == run.workflowVersion } ?: AppGraph.workflows.get(run.workflowId) }.getOrNull()
        val drafts = runCatching { AppGraph.world.drafts() }.getOrDefault(emptyList())
        val s = RunSummary.of(run, wf, drafts)
        when (run.state) {
            RunState.WAITING_FOR_APPROVAL -> postApproval(ctx, run, wf, s)
            RunState.WAITING_FOR_INPUT -> postQuestion(ctx, run, s)
            RunState.COMPLETED, RunState.PARTIALLY_COMPLETED, RunState.FAILED, RunState.CANCELLED -> postDone(ctx, run, wf, s)
            else -> postProgress(ctx, run, wf, s)
        }
    }

    private fun postProgress(ctx: Context, run: Run, wf: Workflow?, s: RunSummary) {
        clearPrompt(ctx, run.id)
        val sender = WhatsAppParser.parsePayload(run.trigger.payload).first
        val who = sender?.trim()?.split(Regex("\\s+"))?.firstOrNull()
        val title = when {
            who != null && wf?.scenario == com.naanstop.kriyanta.core.ScenarioId.ORDERS -> "Preparing $who's order…"
            who != null -> "Working on $who's message…"
            else -> "Running ${wf?.name ?: "your workflow"}…"
        }
        val step = run.steps.values.firstOrNull { it.state == StepState.RUNNING }?.stepId
            ?.let { id -> wf?.steps?.firstOrNull { it.id == id }?.title }
        notify(ctx, progressId(run.id), base(ctx, CHANNEL_ACTIVITY, run.id)
            .setContentTitle(title)
            .setContentText(step ?: wf?.name ?: "Kriyanta")
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build())
    }

    private fun postApproval(ctx: Context, run: Run, wf: Workflow?, s: RunSummary) {
        val stepId = run.steps.values.firstOrNull { it.state == StepState.WAITING_APPROVAL }?.stepId ?: return
        val step = wf?.steps?.firstOrNull { it.id == stepId }
        val isSend = step?.action == ActionId.MESSAGE_SEND || step == null
        val app = if (s.channel == "email") "email" else "WhatsApp"
        // Expanded: "Ready: ₹1,497 · INV-0002 for Priya Nair". Collapsed heads-up has one short line: "Ready: ₹1,497 for Priya".
        val title = if (isSend) "Ready: ${s.headline()}" else "Allow “${step?.title}”?"
        val collapsedTitle = if (isSend && s.total != null && s.firstName != null) "Ready: ${Inr.format(s.total)} for ${s.firstName}" else title
        // With the order's WhatsApp Reply action in hand, approving sends the reply from here: no app opens.
        val asReply = isSend && s.channel != "email" && ReplyRoutes.has(run.id)
        val how = when {
            !isSend -> s.headline()
            asReply -> "Approve & send replies in WhatsApp"
            else -> "Approve & send opens $app"
        }
        val short = listOfNotNull(s.invoiceNo, s.items, how).joinToString(" · ")
        val text = if (s.channel == "email") s.draftText else s.draftText?.let { ConfirmationText.build(it, s, shopName()) }
        val big = buildString {
            s.items?.let { append(it).append('\n') }
            text?.let { append("\n“").append(it).append("”\n") }
            if (asReply) append("\nSends as a WhatsApp reply to ${s.customer ?: "this chat"}. The PDF is one tap after.")
            else if (isSend) append("\n$app · ${s.draftTo?.takeIf { it.isNotBlank() } ?: s.customer ?: "you pick the contact"}")
        }.trim()
        NotificationManagerCompat.from(ctx).cancel(progressId(run.id))
        notifyPrompt(ctx, run.id, "approve:$stepId", base(ctx, CHANNEL_ORDERS, run.id)
            .setContentTitle(collapsedTitle)
            .setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(big.ifEmpty { short }))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true) // re-posted after a process restart: update quietly
            .addAction(0, if (isSend) "Approve & send" else "Approve",
                if (asReply) receiverIntent(ctx, ApprovalReceiver.ACTION_APPROVE, run.id, stepId, mutable = false) else approveIntent(ctx, run.id, stepId))
            .addAction(0, "Reject", receiverIntent(ctx, ApprovalReceiver.ACTION_REJECT, run.id, stepId, mutable = false))
            .addAction(0, "Not an order", receiverIntent(ctx, ApprovalReceiver.ACTION_NOT_ORDER, run.id, null, mutable = false))
            .build())
    }

    private fun postQuestion(ctx: Context, run: Run, s: RunSummary) {
        val c = run.clarification ?: return
        val remote = RemoteInput.Builder(KEY_ANSWER)
            .setLabel("Type your answer")
            .apply { if (c.options.isNotEmpty()) setChoices(c.options.take(5).toTypedArray()) }
            .build()
        val reply = NotificationCompat.Action.Builder(0, "Reply", receiverIntent(ctx, ApprovalReceiver.ACTION_ANSWER, run.id, null, mutable = true))
            .addRemoteInput(remote)
            .setAllowGeneratedReplies(false)
            .build()
        val who = s.customer ?: WhatsAppParser.parsePayload(run.trigger.payload).first
        NotificationManagerCompat.from(ctx).cancel(progressId(run.id))
        notifyPrompt(ctx, run.id, "ask:${c.id}:${c.question}", base(ctx, CHANNEL_ORDERS, run.id)
            .setContentTitle(c.question)
            .setContentText(listOfNotNull(who?.let { "Order from $it" }, "Reply here to continue").joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                listOfNotNull(
                    who?.let { "Order from $it" },
                    if (run.log.any { it.message == com.naanstop.kriyanta.core.INJECTION_NOTE }) "Instruction-like text was treated as data. Nothing was done from it." else null,
                    c.options.takeIf { it.isNotEmpty() }?.joinToString(" / ")).joinToString("\n"),
            ))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true) // re-posted after a process restart: update quietly
            .addAction(reply)
            .addAction(0, "Not an order", receiverIntent(ctx, ApprovalReceiver.ACTION_NOT_ORDER, run.id, null, mutable = false))
            .addAction(0, "Ignore chat", receiverIntent(ctx, ApprovalReceiver.ACTION_MUTE_RUN, run.id, null, mutable = false))
            .build())
    }

    private fun postDone(ctx: Context, run: Run, wf: Workflow?, s: RunSummary) {
        clearPrompt(ctx, run.id)
        if (run.id in quiet) { NotificationManagerCompat.from(ctx).cancel(progressId(run.id)); return }
        val who = s.customer ?: "the customer"
        val sent = run.steps.values.any { st ->
            st.state == StepState.SUCCEEDED && wf?.steps?.firstOrNull { it.id == st.stepId }?.action == ActionId.MESSAGE_SEND
        }
        // The engine ends a rejected send as PARTIALLY_COMPLETED (the send step is skipped).
        val rejected = run.state != RunState.COMPLETED && run.steps.values.any { st ->
            st.state == StepState.SKIPPED && wf?.steps?.firstOrNull { it.id == st.stepId }?.action == ActionId.MESSAGE_SEND
        } && run.log.any { it.message.startsWith("Rejected") }
        val delivery = if (sent) Deliveries.get(run.id) else null
        val amount = listOfNotNull(s.total?.let { Inr.format(it) }, s.invoiceNo).joinToString(" · ").ifEmpty { "confirmation" }
        val (title, text) = when {
            run.state == RunState.COMPLETED && delivery?.kind == Deliveries.Kind.REPLY ->
                "Sent ✓ $amount to $who" to "Replied in WhatsApp. Share PDF sends the invoice to the same chat."
            run.state == RunState.COMPLETED && delivery?.tapToOpen != null ->
                "Tap to send: $amount to $who" to "Opens ${s.firstName ?: "the customer"}'s WhatsApp chat with the message and PDF ready."
            run.state == RunState.COMPLETED && run.allDeduplicated() ->
                "Already done: ${s.headline()}" to "Same order as before. Nothing was added or sent twice."
            run.state == RunState.COMPLETED && sent ->
                "Sent: ${listOfNotNull(s.total?.let { Inr.format(it) }, s.invoiceNo).joinToString(" · ").ifEmpty { "confirmation" }} to $who" to
                    listOfNotNull(s.items, "Opened in ${if (s.channel == "email") "email" else "WhatsApp"} with the invoice attached").joinToString(" · ")
            run.state == RunState.COMPLETED -> "Done: ${s.headline()}" to (wf?.name ?: "Workflow finished")
            rejected -> "Not sent: order for $who" to
                listOfNotNull("You rejected it. Nothing left the phone", s.invoiceNo?.let { "$it stays in your invoices" }).joinToString("; ") + "."
            run.state == RunState.PARTIALLY_COMPLETED ->
                "Stopped safely: ${s.headline()}" to (run.log.lastOrNull { it.level == "warn" }?.message ?: "Some steps were skipped.")
            run.state == RunState.CANCELLED -> "Cancelled: order for $who" to "Nothing left the phone."
            else -> "Couldn't finish ${wf?.name ?: "the run"}" to
                (run.steps.values.firstNotNullOfOrNull { it.error } ?: run.log.lastOrNull { it.level == "error" }?.message ?: "Open Kriyanta to see why.")
        }
        val b = base(ctx, CHANNEL_ACTIVITY, run.id)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
        delivery?.tapToOpen?.let { b.setContentIntent(activityIntent(ctx, run.id, 5, it)) }
        if (delivery != null && delivery.tapToOpen == null && delivery.pdfPath != null) {
            sharePdfIntent(ctx, run.id, delivery, s)?.let { b.addAction(0, "Share PDF", it) }
        }
        b.addAction(0, "Open", reviewIntent(ctx, run.id))
        notify(ctx, progressId(run.id), b.build())
    }

    /** "Share PDF": WhatsApp opens straight in the customer's chat with the invoice attached. */
    private fun sharePdfIntent(ctx: Context, runId: String, d: Deliveries.Entry, s: RunSummary): PendingIntent? {
        val uri = d.pdfPath?.let { WhatsAppShare.shareableUri(ctx, it) } ?: return null
        val caption = listOfNotNull(s.invoiceNo?.let { "Invoice $it" }, s.total?.let { Inr.format(it) }).joinToString(" · ").ifEmpty { null }
        val open = WhatsAppShare.intent(ctx, d.jid, caption, uri, "Share invoice with…")
        return activityIntent(ctx, runId, 6, open)
    }

    private fun activityIntent(ctx: Context, runId: String, slot: Int, i: Intent): PendingIntent =
        PendingIntent.getActivity(ctx, promptId(runId) * 8 + slot, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Adds how the confirmation went out ("Delivered as a WhatsApp reply…") to the finished run's log. */
    private suspend fun recordDelivery(runId: String) {
        notes.remove(runId)?.let { appendLog(runId, it, null) }
        val d = Deliveries.get(runId) ?: return
        appendLog(runId, Deliveries.describe(d)) { run -> run.steps.values.firstOrNull { it.state == StepState.SUCCEEDED && it.stepId.startsWith("send") }?.stepId }
    }

    /** Adds a line to a finished run's log (after the engine's last checkpoint). */
    private suspend fun appendLog(runId: String, line: String, stepOf: ((Run) -> String?)?) {
        kotlinx.coroutines.delay(400) // let the engine's last checkpoint land first
        runCatching {
            val run = AppGraph.runs.load(runId) ?: return
            if (!OrderDetection.isFinished(run.state) || run.log.any { it.message == line }) return
            AppGraph.runs.save(run.copy(log = run.log + com.naanstop.kriyanta.core.LogEntry(System.currentTimeMillis(), "info", stepOf?.invoke(run), line)))
        }.onFailure { Log.w(TAG, "Could not add to the log of $runId", it) }
    }

    // ───────────── not an order / possible orders ─────────────

    /** Runs ended without a "Cancelled" notification (Not an order, Ignore chat, cleanup). */
    private val quiet: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val notes = ConcurrentHashMap<String, String>()

    /**
     * "Not an order": cancels the run and clears its notifications. A cancelled run does not count toward minutes saved.
     * Works for a live run and for one left over from before a restart.
     */
    fun notAnOrder(context: Context, runId: String) = cancelQuietly(runId, "Marked as not an order by you", context)

    fun cancelQuietly(runId: String, why: String, context: Context? = app) {
        quiet.add(runId)
        context?.let { clearPrompt(it, runId); NotificationManagerCompat.from(it).cancel(progressId(runId)) }
        val live = runCatching { AppGraph.engine.controller(runId) }.getOrNull()
        if (live != null) {
            notes[runId] = why
            watch(live)
            live.cancel()
            return
        }
        // Not running in this process: mark the saved run cancelled directly (no need to resume it just to stop it).
        runCatching {
            val run = AppGraph.runs.load(runId) ?: return
            if (OrderDetection.isFinished(run.state)) return
            val now = System.currentTimeMillis()
            AppGraph.runs.save(run.copy(state = RunState.CANCELLED, clarification = null, finishedAt = now,
                log = run.log + com.naanstop.kriyanta.core.LogEntry(now, "warn", null, why)))
        }.onFailure { Log.w(TAG, "Could not cancel $runId", it) }
    }

    /** "Possible order from Dhruv": quiet, on its own channel. Process starts the run; Ignore chat mutes the sender. */
    fun postMaybe(msg: IncomingMessage, conversationJid: String?) {
        val ctx = app ?: return
        val id = maybeId(msg.sender)
        fun action(action: String, slot: Int) = PendingIntent.getBroadcast(ctx, id * 4 + slot,
            Intent(ctx, ApprovalReceiver::class.java).apply {
                this.action = action
                data = Uri.parse("kriyanta-maybe://${id}/${msg.at}")
                putExtra(ApprovalReceiver.EXTRA_SENDER, msg.sender)
                putExtra(ApprovalReceiver.EXTRA_TEXT, msg.text)
                putExtra(ApprovalReceiver.EXTRA_AT, msg.at)
                putExtra(ApprovalReceiver.EXTRA_PHONE, msg.phone)
                putExtra(ApprovalReceiver.EXTRA_JID, conversationJid)
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(ctx, id, NotificationCompat.Builder(ctx, CHANNEL_MAYBE)
            .setSmallIcon(R.drawable.ic_stat_kriyanta)
            .setColor(NAVY)
            .setContentTitle("Possible order from ${msg.sender}")
            .setContentText(msg.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("“${msg.text}”\nNothing runs unless you tap Process."))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(6 * 3600_000L)
            .addAction(0, "Process", action(ApprovalReceiver.ACTION_PROCESS, 1))
            .addAction(0, "Ignore chat", action(ApprovalReceiver.ACTION_MUTE_SENDER, 2))
            .build())
    }

    fun clearMaybe(context: Context, sender: String) = NotificationManagerCompat.from(context).cancel(maybeId(sender))

    private fun maybeId(sender: String) = ((sender.lowercase().hashCode() and 0x0FFFFFFF) or 0x40000000) and 0x7FFFFFF0

    private fun shopName(): String? = runCatching { AppGraph.world.shopName }.getOrNull()

    private fun base(ctx: Context, channel: String, runId: String) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_kriyanta)
        .setColor(NAVY)
        .setContentIntent(reviewIntent(ctx, runId))
        .setShowWhen(true)

    /**
     * Posts the Approve / question prompt. The same prompt again (e.g. re-posted after a process restart) updates in
     * place without buzzing (setOnlyAlertOnce); a different prompt replaces the old one and alerts as a heads-up.
     */
    private fun notifyPrompt(ctx: Context, runId: String, key: String, n: android.app.Notification) {
        val id = promptId(runId)
        val showing = runCatching {
            ctx.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id }
        }.getOrNull()
        if (showing != null && showing.notification.extras.getString(EXTRA_PROMPT_KEY) != key) clearPrompt(ctx, runId)
        n.extras.putString(EXTRA_PROMPT_KEY, key)
        notify(ctx, id, n)
    }

    private fun notify(ctx: Context, id: Int, n: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; skipping notification")
            return
        }
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification blocked", e)
        }
    }

    // ───────────── intents ─────────────

    fun runUri(runId: String): Uri = Uri.parse("kriyanta://run/$runId")

    /** Approve must start an activity (MainActivity → NotificationTrampoline), not a broadcast: Android blocks
     *  activity starts from a receiver, and approving opens WhatsApp. */
    private fun approveIntent(ctx: Context, runId: String, stepId: String): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = runUri(runId).buildUpon().appendQueryParameter("approve", stepId).build()
            putExtra(EXTRA_ACTION, ACTION_APPROVE)
            putExtra(EXTRA_RUN_ID, runId)
            putExtra(EXTRA_STEP_ID, stepId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(ctx, promptId(runId) * 4 + 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun reviewIntent(ctx: Context, runId: String): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = runUri(runId)
            putExtra(EXTRA_ACTION, ACTION_REVIEW)
            putExtra(EXTRA_RUN_ID, runId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(ctx, promptId(runId) * 4 + 2, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun receiverIntent(ctx: Context, action: String, runId: String, stepId: String?, mutable: Boolean): PendingIntent {
        val i = Intent(ctx, ApprovalReceiver::class.java).apply {
            this.action = action
            data = runUri(runId) // distinct per run, so PendingIntents of two runs never merge
            putExtra(EXTRA_RUN_ID, runId)
            stepId?.let { putExtra(EXTRA_STEP_ID, it) }
        }
        // RemoteInput fills the intent in, so the reply PendingIntent has to be mutable.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE)
        return PendingIntent.getBroadcast(ctx, promptId(runId) * 4 + (if (mutable) 3 else 0), i, flags)
    }
}
