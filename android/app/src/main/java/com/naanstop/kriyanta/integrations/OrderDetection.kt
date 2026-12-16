package com.naanstop.kriyanta.integrations

import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.Workflow

/** Pure decisions for the WhatsApp watcher: is this message for the auto workflow, and is it a repeat? */
object OrderDetection {

    /** Should this message start the workflow? Orders: core's order detector. Events: a registration request. */
    fun shouldTrigger(workflow: Workflow, text: String, catalog: List<CatalogItem>): Boolean = when (workflow.scenario) {
        ScenarioId.ORDERS -> looksLikeOrder(text, catalog)
        ScenarioId.EVENTS -> REGISTER.containsMatchIn(text)
        ScenarioId.EXPENSES -> false // photo-triggered; a receipt is shared into Kriyanta, not read from a notification
    }

    private val REGISTER = Regex("\\b(register|registration|sign me up|enrol|enroll)\\b", RegexOption.IGNORE_CASE)

    /** Core's detector (catalogue product, or a count + product-like word; Hinglish aware). */
    fun looksLikeOrder(text: String, catalog: List<CatalogItem>): Boolean = com.naanstop.kriyanta.core.looksLikeOrder(text, catalog)

    private val FINISHED = setOf(RunState.COMPLETED, RunState.FAILED, RunState.CANCELLED, RunState.PARTIALLY_COMPLETED)

    fun isFinished(state: RunState) = state in FINISHED

    /**
     * The same customer sending the same text again (within [windowMs]) is the same order. Returns the earlier run
     * for this workflow whose trigger has the same sender + text, newest first, so the caller can reuse its payload:
     * the engine's idempotency ledger then deduplicates every side effect instead of making INV-0003.
     */
    fun earlierRunFor(runs: List<Run>, workflowId: String, sender: String, text: String, now: Long, windowMs: Long = 24 * 3600_000L): Run? {
        val s = norm(sender)
        val t = norm(text)
        return runs.asSequence()
            .filter { it.workflowId == workflowId && now - it.startedAt in 0..windowMs }
            .filter {
                val (rs, rt) = WhatsAppParser.parsePayload(it.trigger.payload)
                rs != null && norm(rs) == s && norm(rt) == t
            }
            .maxByOrNull { it.startedAt }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()
}
