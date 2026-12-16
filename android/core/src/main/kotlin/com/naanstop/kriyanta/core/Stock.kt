package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Stock guards. A shop must not confirm or bill items it does not have, whoever proposed the workflow (Gemini, the
 * rule compiler, voice or a screen recording). So the compiler adds them to every workflow that sells catalogue
 * items, the way it insists on approval before a message leaves the phone:
 *
 *   stock.check   right after the catalogue lookup; every step that is not needed to run the check waits for it,
 *                 so nothing is recorded, totalled, billed or sent before stock is confirmed (or the owner chose
 *                 a smaller quantity, which then flows into the total, the bill and the message)
 *   stock.deduct  after the confirmation is sent (approved), so a rejected order takes nothing off the stock
 */

/** The workflow with stock guards added if it sells catalogue items and has none yet; otherwise unchanged. */
fun withStockGuards(wf: Workflow): Workflow {
    val lookup = wf.steps.firstOrNull { it.action == ActionId.CATALOG_LOOKUP } ?: return wf
    val quantity = quantityInput(wf, lookup) ?: return wf
    val sku = JsonPrimitive("{{${lookup.id}.sku}}")
    var steps = wf.steps

    val existing = steps.firstOrNull { it.action == ActionId.STOCK_CHECK }
    val checkId = existing?.id ?: freeId(steps, "check_stock")
    if (existing == null) {
        val check = Step(checkId, ActionId.STOCK_CHECK, "Check stock", linkedMapOf("sku" to sku, "quantity" to quantity), listOf(lookup.id))
        val at = steps.indexOfFirst { it.id == lookup.id } + 1
        steps = steps.take(at) + check + steps.drop(at)
        val before = ancestors(wf.copy(steps = steps), checkId) + checkId
        steps = steps.map { s -> if (s.id in before || checkId in s.dependsOn) s else s.copy(dependsOn = s.dependsOn + checkId) }
    }

    if (steps.none { it.action == ActionId.STOCK_DEDUCT }) {
        val sideEffects = steps.filter { Registry.ACTIONS[it.action]?.sideEffect == true }
        val after = sideEffects.filter { it.action == ActionId.MESSAGE_SEND }.ifEmpty { sideEffects }.map { it.id }.ifEmpty { listOf(checkId) }
        val orderRef = orderReference(wf, quantity)
        steps = steps + Step(
            freeId(steps, "deduct_stock"), ActionId.STOCK_DEDUCT, "Take sold items off the stock",
            linkedMapOf("sku" to sku, "quantity" to quantity, "order_ref" to orderRef), after,
        )
    }
    return wf.copy(steps = steps)
}

/** The workflow without its stock steps (used when the catalogue lookup is replaced by a fixed price). */
internal fun withoutStockGuards(wf: Workflow): Workflow {
    val ids = wf.steps.filter { it.action == ActionId.STOCK_CHECK || it.action == ActionId.STOCK_DEDUCT }.map { it.id }.toSet()
    if (ids.isEmpty()) return wf
    return wf.copy(steps = wf.steps.filter { it.id !in ids }.map { s -> s.copy(dependsOn = s.dependsOn.filter { it !in ids }) })
}

/** Whether [withStockGuards] would change the workflow (for the reasoning line and for upgrading saved workflows). */
fun needsStockGuards(wf: Workflow): Boolean = withStockGuards(wf) != wf

/**
 * The order quantity: the other factor of the multiply that uses the looked-up price, else an extracted field
 * called quantity/qty. Null when the workflow has no quantity (then there is nothing to check).
 */
private fun quantityInput(wf: Workflow, lookup: Step): JsonElement? {
    for (s in wf.steps.filter { it.action == ActionId.MATH_MULTIPLY }) {
        val a = s.inputs["a"]
        val b = s.inputs["b"]
        if (singleRef(b)?.root == lookup.id && a != null) return a
        if (singleRef(a)?.root == lookup.id && b != null) return b
    }
    for (s in wf.steps.filter { it.action == ActionId.AI_EXTRACT }) {
        val field = (s.inputs["schema"] as? JsonObject)?.keys?.firstOrNull { Regex("""^(quantity|qty)$""", RegexOption.IGNORE_CASE).matches(it) }
        if (field != null) return JsonPrimitive("{{${s.id}.$field}}")
    }
    return null
}

/** What tells two orders apart: the text the quantity was extracted from (the order message). */
private fun orderReference(wf: Workflow, quantity: JsonElement): JsonElement {
    val source = singleRef(quantity)?.root?.let { root -> wf.steps.firstOrNull { it.id == root } }
    return source?.inputs?.get("text") ?: JsonPrimitive("{{trigger.message}}")
}

private fun ancestors(wf: Workflow, id: String): Set<String> {
    val deps = dependencies(wf)
    val seen = mutableSetOf<String>()
    val todo = ArrayDeque(deps[id] ?: emptySet())
    while (todo.isNotEmpty()) {
        val d = todo.removeFirst()
        if (seen.add(d)) todo.addAll(deps[d] ?: emptySet())
    }
    return seen
}

private fun freeId(steps: List<Step>, base: String): String {
    val ids = steps.map { it.id }.toSet()
    if (base !in ids) return base
    var n = 2
    while ("${base}_$n" in ids) n++
    return "${base}_$n"
}
