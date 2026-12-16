package com.naanstop.kriyanta.integrations

import com.naanstop.kriyanta.core.ActionId
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.Workflow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * What a run is about, in words a shopkeeper reads on a lock screen:
 * "Ready: ₹1,497 · INV-0002 for Priya Nair". Pure (JVM-testable); reads step inputs/outputs by action, so it
 * works for any compiled workflow, Gemini's or the on-device compiler's.
 */
data class RunSummary(
    val customer: String?,
    val items: String?,          // "3 × Black T-shirt"
    val total: Double?,
    val invoiceNo: String?,
    val draftText: String?,
    val draftTo: String?,
    val channel: String?,        // "whatsapp" | "email"
    val workflowName: String?,
) {
    val firstName: String? get() = customer?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() && it.any(Char::isLetter) }

    /** "₹1,497 · INV-0002 for Priya Nair" (parts that are unknown are left out). */
    fun headline(): String {
        val parts = listOfNotNull(total?.let { Inr.format(it) }, invoiceNo)
        val head = parts.joinToString(" · ")
        return when {
            head.isNotEmpty() && customer != null -> "$head for $customer"
            head.isNotEmpty() -> head
            customer != null -> "Order from $customer"
            else -> workflowName ?: "Your workflow"
        }
    }

    /** "3 × Black T-shirt · ₹1,497 · INV-0002 for Priya Nair" */
    fun longHeadline(): String = listOfNotNull(items, headline()).joinToString(" · ")

    companion object {
        fun of(run: Run, workflow: Workflow?, drafts: List<Draft> = emptyList()): RunSummary {
            val stepsByAction: List<Pair<String, String>> = workflow?.steps?.map { it.id to it.action }
                ?: run.steps.keys.map { it to "" }
            fun io(action: String): List<Map<String, JsonElement>> = stepsByAction.filter { it.second == action }.flatMap { (id, _) ->
                val sr = run.steps[id] ?: return@flatMap emptyList()
                listOfNotNull(sr.resolvedInputs, sr.output)
            }
            val allOutputs = run.steps.values.mapNotNull { it.output }

            val invoice = io(ActionId.INVOICE_GENERATE)
            val prepare = io(ActionId.MESSAGE_PREPARE)
            val extract = io(ActionId.AI_EXTRACT)

            val invoiceNo = invoice.firstString("invoice_no")
                ?: io(ActionId.ID_GENERATE).firstString("id")?.takeIf { it.startsWith("INV", ignoreCase = true) }
            val customer = invoice.firstString("customer")
                ?: extract.firstString("customer", "customer_name", "name")
                ?: allOutputs.firstString("customer", "customer_name")
                ?: WhatsAppParser.parsePayload(run.trigger.payload).first
            val total = invoice.firstNumber("total")
                ?: extract.firstNumber("total", "amount")
                ?: io(ActionId.MATH_MULTIPLY).firstNumber("result", "value", "product")
                ?: io(ActionId.MATH_ADD).firstNumber("result", "value", "sum")
            val items = invoice.firstOrNull { it["items"] is JsonArray }?.get("items")?.let { describeItems(it as JsonArray) }
                ?: run {
                    val qty = extract.firstNumber("quantity", "qty")
                    val product = io(ActionId.CATALOG_LOOKUP).firstString("name", "product") ?: extract.firstString("product", "item")
                    if (qty != null && product != null) "${Inr.number(qty)} × $product" else product
                }

            val draftRef = prepare.firstString("draft_ref")
            val draft = drafts.firstOrNull { it.id == draftRef } ?: drafts.lastOrNull { it.runId == run.id }
            return RunSummary(
                customer = customer,
                items = items,
                total = total,
                invoiceNo = invoiceNo,
                draftText = draft?.text ?: prepare.firstString("text"),
                draftTo = draft?.to ?: prepare.firstString("to"),
                channel = draft?.channel ?: prepare.firstString("channel"),
                workflowName = workflow?.name,
            )
        }

        private fun describeItems(items: JsonArray): String? = items.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val qty = (o["qty"] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
            if (qty != null) "${Inr.number(qty)} × $name" else name
        }.joinToString(", ").takeIf { it.isNotEmpty() }

        private fun List<Map<String, JsonElement>>.firstString(vararg keys: String): String? {
            for (m in this) for (k in keys) {
                val v = (m[k] as? JsonPrimitive)?.contentOrNull?.trim()
                if (!v.isNullOrEmpty() && v != "null") return v
            }
            return null
        }

        private fun List<Map<String, JsonElement>>.firstNumber(vararg keys: String): Double? {
            for (m in this) for (k in keys) {
                val p = m[k] as? JsonPrimitive ?: continue
                (p.doubleOrNull ?: p.contentOrNull?.replace(",", "")?.toDoubleOrNull())?.let { return it }
            }
            return null
        }
    }
}

/** True when the run finished without doing anything new: every side effect was already done by an earlier run. */
fun Run.allDeduplicated(): Boolean =
    state == RunState.COMPLETED && steps.values.any { it.state == StepState.DEDUPLICATED } &&
        steps.values.none { it.state == StepState.SUCCEEDED && it.idempotencyKey != null }

/** Indian money format: ₹1,497 · ₹1,49,700 · ₹12.50 */
object Inr {
    fun format(amount: Double): String = "₹" + number(amount)

    fun number(n: Double): String {
        val negative = n < 0
        val rounded = Math.round(Math.abs(n) * 100) / 100.0
        val whole = rounded.toLong()
        val paise = Math.round((rounded - whole) * 100)
        val digits = whole.toString()
        val grouped = if (digits.length <= 3) digits else {
            val head = digits.dropLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
        }
        val frac = if (paise == 0L) "" else "." + paise.toString().padStart(2, '0')
        return (if (negative) "-" else "") + grouped + frac
    }
}
