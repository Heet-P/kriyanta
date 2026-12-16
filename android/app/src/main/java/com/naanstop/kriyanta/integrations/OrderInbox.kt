package com.naanstop.kriyanta.integrations

import android.util.Log
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.RunTrigger
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.TriggerType
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.FileWorld
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The path every WhatsApp message takes, from the real listener and from DebugTriggers alike:
 * parse → drop re-posts → remember the phone → is it for the auto workflow? → startRun → RunNotifier.
 */
object OrderInbox {
    private const val TAG = "KriyantaInbox"
    private val reposts = RepostFilter()

    enum class Outcome { STARTED, REPEAT, ALREADY_RUNNING, MAYBE, NOT_AN_ORDER, MUTED, AUTO_OFF, NO_WORKFLOW, NOT_READY, FAILED }

    data class Event(val at: Long, val sender: String, val text: String, val outcome: Outcome, val runId: String? = null, val detail: String? = null)

    private val _events = MutableStateFlow<List<Event>>(emptyList())
    /** The last 20 messages the watcher saw and what it did with each (for a Settings "watcher log"). */
    val events: StateFlow<List<Event>> = _events.asStateFlow()

    /**
     * A notification was posted. Returns what happened to each new message in it. [reply]: the notification's
     * WhatsApp Reply action, kept for the run so the approved confirmation can go out as a reply.
     */
    fun onNotification(raw: RawNotification, reply: ReplyRoutes.Route? = null): List<Event> =
        WhatsAppParser.parse(raw).filter { reposts.firstTime(it) }.map {
            handle(it, reply, raw.shortcutId?.takeIf { j -> Delivery.isChatJid(j) && !raw.isGroupConversation })
        }

    /** Notifications already on screen when the listener connects are history, not new messages. */
    fun markSeen(raw: RawNotification) = WhatsAppParser.parse(raw).forEach { reposts.markSeen(it) }

    fun handle(msg: IncomingMessage, reply: ReplyRoutes.Route? = null, conversationJid: String? = null): Event {
        val event = try {
            decide(msg, reply, conversationJid)
        } catch (e: Exception) {
            Log.w(TAG, "Could not handle message from ${msg.sender}", e)
            Event(System.currentTimeMillis(), msg.sender, msg.text, Outcome.FAILED, detail = e.message)
        }
        Log.i(TAG, "${event.outcome} ${event.runId ?: ""} ← ${msg.sender}: ${msg.text.take(60)}")
        _events.update { (listOf(event) + it).take(20) }
        return event
    }

    private fun decide(msg: IncomingMessage, reply: ReplyRoutes.Route?, conversationJid: String?): Event {
        val now = System.currentTimeMillis()
        fun event(o: Outcome, runId: String? = null, detail: String? = null) = Event(now, msg.sender, msg.text, o, runId, detail)
        if (!graphReady()) return event(Outcome.NOT_READY, detail = "App is still starting")

        msg.phone?.let { phone -> (AppGraph.world as? FileWorld)?.rememberPhone(msg.sender, "+$phone") }

        val settings = AppGraph.settings.settings.value
        if (!settings.autoTrigger) return event(Outcome.AUTO_OFF)
        val workflow = autoWorkflow(settings.autoWorkflowId) ?: return event(Outcome.NO_WORKFLOW)
        if (ChatMutes.isMuted(msg.sender, conversationJid)) return event(Outcome.MUTED)
        val tier = OrderDetection.tierFor(workflow, msg.text, AppGraph.world.catalog(), msg.sender, msg.group != null)
        val why = if (workflow.scenario == ScenarioId.ORDERS) OrderDetection.explain(msg.text, msg.sender, msg.group != null, AppGraph.world.catalog()).reason else null
        when (tier) {
            OrderDetection.Tier.IGNORE -> return event(Outcome.NOT_AN_ORDER, detail = why)
            OrderDetection.Tier.MAYBE -> {
                // Not sure: offer it quietly ("Process" / "Ignore chat") instead of starting a run.
                reply?.let { maybeRoutes[maybeKey(msg)] = it }
                RunNotifier.postMaybe(msg, conversationJid)
                return event(Outcome.MAYBE, detail = why)
            }
            OrderDetection.Tier.ORDER -> {}
        }
        return start(msg, workflow, reply, conversationJid, now).let { (o, runId) -> event(o, runId, why) }
    }

    private val maybeRoutes = java.util.concurrent.ConcurrentHashMap<String, ReplyRoutes.Route>()
    fun maybeKey(msg: IncomingMessage) = "${msg.sender}|${msg.at}|${msg.text.hashCode()}"

    /** "Process" on a "Possible order" notification: run it as an order (the shopkeeper decided). */
    fun process(msg: IncomingMessage, conversationJid: String?): Event {
        val now = System.currentTimeMillis()
        val event = runCatching {
            val workflow = autoWorkflow(AppGraph.settings.settings.value.autoWorkflowId)
                ?: return@runCatching Event(now, msg.sender, msg.text, Outcome.NO_WORKFLOW)
            val (o, runId) = start(msg, workflow, maybeRoutes.remove(maybeKey(msg)), conversationJid, now)
            Event(now, msg.sender, msg.text, o, runId, "you chose Process")
        }.getOrElse { Event(now, msg.sender, msg.text, Outcome.FAILED, detail = it.message) }
        Log.i(TAG, "${event.outcome} ${event.runId ?: ""} ← ${msg.sender} (Process tapped)")
        _events.update { (listOf(event) + it).take(20) }
        return event
    }

    private fun start(msg: IncomingMessage, workflow: Workflow, reply: ReplyRoutes.Route?, conversationJid: String?, now: Long): Pair<Outcome, String?> {
        val origin = ReplyMatch.Origin(msg.sender, msg.phone, conversationJid)
        val settings = AppGraph.settings.settings.value
        val earlier = OrderDetection.earlierRunFor(AppGraph.runs.all(), workflow.id, msg.sender, msg.text, now)
        if (earlier != null && !OrderDetection.isFinished(earlier.state)) {
            // The same order is already waiting (e.g. for approval): show that one again, don't start a twin.
            if (msg.group == null) ReplyRoutes.remember(earlier.id, origin, reply)
            val controller = RunNotifier.controllerFor(earlier.id)
            controller?.let { RunNotifier.watch(it, alert = true) }
            return Outcome.ALREADY_RUNNING to earlier.id
        }
        // A repeat of a finished order reuses the first payload, so the engine's ledger deduplicates every side effect.
        val payload = earlier?.trigger?.payload ?: WhatsAppParser.formatPayload(msg.sender, msg.text, msg.at)
        val controller = AppGraph.engine.startRun(
            workflow,
            RunTrigger(TriggerType.SHARED_MESSAGE, payload, source = "whatsapp_notification"),
            offline = settings.offline,
        )
        if (msg.group == null) ReplyRoutes.remember(controller.runId, origin, reply)
        RunNotifier.watch(controller)
        return (if (earlier != null) Outcome.REPEAT else Outcome.STARTED) to controller.runId
    }

    /**
     * Runs the old, looser detector started that are still waiting for an answer, re-checked with today's rules:
     * if the message is not an order (a time, a link, chit-chat), the run is cancelled quietly. Called at start.
     */
    fun cleanupJunk(): Int {
        if (!graphReady()) return 0
        val catalog = runCatching { AppGraph.world.catalog() }.getOrDefault(emptyList())
        var n = 0
        for (run in AppGraph.runs.all()) {
            if (run.state != com.naanstop.kriyanta.core.RunState.WAITING_FOR_INPUT || run.trigger.source != "whatsapp_notification") continue
            val wf = AppGraph.workflows.get(run.workflowId)
            if (wf != null && wf.scenario != ScenarioId.ORDERS) continue
            val (sender, text) = WhatsAppParser.parsePayload(run.trigger.payload)
            val v = OrderDetection.explain(text, sender, false, catalog)
            if (v.tier != OrderDetection.Tier.IGNORE) continue
            RunNotifier.cancelQuietly(run.id, "Not an order (${v.reason}); cancelled by the stricter WhatsApp filter")
            Log.i(TAG, "Cleared ${run.id} ← ${sender ?: "?"}: ${text.take(40)} (${v.reason})")
            n++
        }
        return n
    }

    /** The workflow chosen in Settings, else the newest message-triggered orders workflow. */
    fun autoWorkflow(id: String?): Workflow? {
        id?.let { AppGraph.workflows.get(it) }?.let { return it }
        val candidates = AppGraph.workflows.all.value.filter { it.trigger.type == TriggerType.SHARED_MESSAGE }
        return candidates.filter { it.scenario == ScenarioId.ORDERS }.maxByOrNull { it.createdAt } ?: candidates.maxByOrNull { it.createdAt }
    }

    private fun graphReady(): Boolean = runCatching {
        AppGraph.engine; AppGraph.settings; AppGraph.workflows; AppGraph.world; AppGraph.runs
    }.isSuccess
}
