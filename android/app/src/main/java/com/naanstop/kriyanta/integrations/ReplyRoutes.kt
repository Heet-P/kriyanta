package com.naanstop.kriyanta.integrations

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * The Reply action of the WhatsApp notification an order came in on, kept per run so the approved confirmation can be
 * sent as a WhatsApp reply (the same thing as typing in the notification's Reply box) without opening WhatsApp.
 *
 * PendingIntents cannot be saved to disk, so routes live in memory: after a process restart a run falls back to
 * opening the chat. The chat id (and the sender's number, when the notification had one) is saved, so "Share PDF"
 * still opens the right chat later.
 */
object ReplyRoutes {
    private const val TAG = "KriyantaReply"
    private const val MAX_AGE_MS = 24 * 3600_000L
    private const val PREFS = "kriyanta_reply_routes"

    class Route(
        val reply: PendingIntent,
        val inputs: Array<RemoteInput>,
        /** The notification's conversation id ("<digits>@s.whatsapp.net" or "<id>@lid"); null if it had none. */
        val conversationJid: String?,
        val senderPhone: String?,
        val capturedAt: Long = System.currentTimeMillis(),
    )

    private val byRun = ConcurrentHashMap<String, Route>()
    @Volatile private var app: Context? = null

    /** RunNotifier.attach calls this at app start. */
    fun init(context: Context) { app = context.applicationContext }

    /** The Reply action of a 1:1 WhatsApp chat notification, or null (groups are never replied to). */
    fun capture(sbn: StatusBarNotification, raw: RawNotification): Route? {
        if (raw.isGroupConversation || raw.isGroupSummary) return null
        if (raw.shortcutId?.endsWith("@g.us") == true) return null
        val n = sbn.notification
        val candidates = n.actions.orEmpty().toList() + wearableActions(n)
        val action = candidates.filter { a -> a.actionIntent != null && a.remoteInputs?.any { !isDataOnly(it) } == true }
            .sortedByDescending { if (Build.VERSION.SDK_INT >= 28 && it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY) 1 else 0 }
            .firstOrNull() ?: return null
        val jid = raw.shortcutId?.takeIf { Delivery.isChatJid(it) }
        return Route(action.actionIntent, action.remoteInputs, jid, null)
    }

    /**
     * Remembers where a run's order came from (saved, so it survives a restart) and links the captured Reply action
     * to the run (in memory). Called for the run a message started, or the run already waiting for that order.
     */
    fun remember(runId: String, origin: ReplyMatch.Origin, route: Route?) {
        prefs()?.edit()
            ?.putString("sender:$runId", origin.sender)
            ?.putString("jid:$runId", origin.conversationJid ?: route?.conversationJid)
            ?.putString("phone:$runId", origin.phone)
            ?.apply()
        if (route != null) {
            byRun[runId] = Route(route.reply, route.inputs, route.conversationJid ?: origin.conversationJid, origin.phone, route.capturedAt)
            missed.remove(runId)
        }
        prune()
    }

    /**
     * The run's Reply action. If the process was restarted since the order came in (memory gone), it is captured
     * again from WhatsApp's notification for that chat, as long as that notification is still on screen.
     */
    fun get(runId: String?): Route? {
        runId ?: return null
        byRun[runId]?.takeIf { System.currentTimeMillis() - it.capturedAt < MAX_AGE_MS }?.let { return it }
        return recapture(runId)
    }

    private val missed = ConcurrentHashMap<String, Long>()

    private fun recapture(runId: String): Route? {
        val p = prefs() ?: return null
        if (p.getBoolean("sent:$runId", false)) return null
        val sender = p.getString("sender:$runId", null) ?: return null
        val now = System.currentTimeMillis()
        if (missed[runId]?.let { now - it < 5_000 } == true) return null // the approval sheet asks on every recomposition
        val origin = ReplyMatch.Origin(sender, p.getString("phone:$runId", null), p.getString("jid:$runId", null))
        val active = WhatsAppListenerService.activeWhatsApp()
        val i = ReplyMatch.best(origin, active.map { it.second })
        val route = i?.let { runCatching { capture(active[it].first, active[it].second) }.getOrNull() }
        if (route == null) {
            missed[runId] = now
            return null
        }
        Log.i(TAG, "Reply action for $runId captured again from WhatsApp's notification")
        return Route(route.reply, route.inputs, route.conversationJid ?: origin.conversationJid, origin.phone).also { byRun[runId] = it }
    }

    /** True when the run's confirmation can go out as a WhatsApp reply. */
    fun has(runId: String?): Boolean = get(runId) != null

    /** The chat the order came from, also after a restart. */
    fun conversationJid(runId: String?): String? =
        runId?.let { get(it)?.conversationJid ?: prefs()?.getString("jid:$it", null) }

    fun senderPhone(runId: String?): String? =
        runId?.let { get(it)?.senderPhone ?: prefs()?.getString("phone:$it", null) }

    /**
     * Sends [text] through the run's Reply action. False if there is none or WhatsApp no longer accepts it
     * (cancelled PendingIntent); the caller then opens the chat instead.
     */
    fun send(context: Context, runId: String, text: String): Boolean {
        val route = get(runId) ?: return false
        val results = Bundle().apply { route.inputs.filterNot { isDataOnly(it) }.forEach { putCharSequence(it.resultKey, text) } }
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(route.inputs, fill, results)
        if (Build.VERSION.SDK_INT >= 28) RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            route.reply.send(context, 0, fill)
            Log.i(TAG, "Replied in WhatsApp for $runId")
            byRun.remove(runId) // one confirmation per order
            prefs()?.edit()?.putBoolean("sent:$runId", true)?.apply()
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "WhatsApp's reply action is no longer valid for $runId")
            byRun.remove(runId)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Reply failed for $runId", e)
            false
        }
    }

    private fun wearableActions(n: Notification): List<Notification.Action> =
        runCatching { Notification.WearableExtender(n).actions }.getOrNull().orEmpty()

    private fun isDataOnly(input: RemoteInput): Boolean =
        Build.VERSION.SDK_INT >= 26 && input.isDataOnly

    private fun prune() {
        val now = System.currentTimeMillis()
        byRun.entries.removeIf { now - it.value.capturedAt > MAX_AGE_MS }
        missed.entries.removeIf { now - it.value > MAX_AGE_MS }
    }

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
