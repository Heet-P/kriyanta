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

    enum class Outcome { STARTED, REPEAT, ALREADY_RUNNING, NOT_AN_ORDER, AUTO_OFF, NO_WORKFLOW, NOT_READY, FAILED }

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
        val origin = ReplyMatch.Origin(msg.sender, msg.phone, conversationJid)
        val now = System.currentTimeMillis()
        fun event(o: Outcome, runId: String? = null, detail: String? = null) = Event(now, msg.sender, msg.text, o, runId, detail)
        if (!graphReady()) return event(Outcome.NOT_READY, detail = "App is still starting")

        msg.phone?.let { phone -> (AppGraph.world as? FileWorld)?.rememberPhone(msg.sender, "+$phone") }

        val settings = AppGraph.settings.settings.value
        if (!settings.autoTrigger) return event(Outcome.AUTO_OFF)
        val workflow = autoWorkflow(settings.autoWorkflowId) ?: return event(Outcome.NO_WORKFLOW)
        if (!OrderDetection.shouldTrigger(workflow, msg.text, AppGraph.world.catalog())) return event(Outcome.NOT_AN_ORDER)

        val earlier = OrderDetection.earlierRunFor(AppGraph.runs.all(), workflow.id, msg.sender, msg.text, now)
        if (earlier != null && !OrderDetection.isFinished(earlier.state)) {
            // The same order is already waiting (e.g. for approval): show that one again, don't start a twin.
            if (msg.group == null) ReplyRoutes.remember(earlier.id, origin, reply)
            val controller = RunNotifier.controllerFor(earlier.id)
            controller?.let { RunNotifier.watch(it, alert = true) }
            return event(Outcome.ALREADY_RUNNING, earlier.id)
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
        return event(if (earlier != null) Outcome.REPEAT else Outcome.STARTED, controller.runId)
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
