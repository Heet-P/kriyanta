package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of app/src/engine/validate.test.ts. */
class ValidateTest {
    private fun str(v: String): JsonElement = JsonPrimitive(v)

    private fun wf(steps: List<Step>) = Workflow(
        "wf-test", "test", 1, ScenarioId.ORDERS, WorkflowTrigger(TriggerType.SHARED_MESSAGE, ""),
        constants = mapOf("shop" to JsonPrimitive("Sharma Fashion House")), steps = steps, createdAt = 0,
    )

    private val extract = Step("extract", ActionId.AI_EXTRACT, "Extract", mapOf(
        "text" to str("{{trigger.message}}"),
        "schema" to jsonOf("product" to js("string"), "quantity" to js("integer"), "phone" to js("phone")),
    ))
    private val lookup = Step("price", ActionId.CATALOG_LOOKUP, "Price", mapOf("product" to str("{{extract.product}}")))
    private val total = Step("total", ActionId.MATH_MULTIPLY, "Total", mapOf("a" to str("{{extract.quantity}}"), "b" to str("{{price.unit_price}}")))
    private val prepare = Step("prepare", ActionId.MESSAGE_PREPARE, "Draft", mapOf(
        "to" to str("{{extract.phone}}"), "text" to str("Total ₹{{total.result}} from {{const.shop}}"), "channel" to str("whatsapp"),
    ))
    private val send = Step("send", ActionId.MESSAGE_SEND, "Send", mapOf("draft_ref" to str("{{prepare.draft_ref}}")), listOf("prepare"), requiresApproval = true)

    private fun valid() = wf(listOf(extract, lookup, total, prepare, send))
    private fun Workflow.with(i: Int, f: (Step) -> Step) = copy(steps = steps.mapIndexed { j, s -> if (j == i) f(s) else s })
    private fun codes(w: Workflow) = validateWorkflow(w).filter { it.severity == "error" }.map { it.code }

    @Test fun `accepts a correct workflow`() = assertEquals(emptyList<ValidationIssue>(), validateWorkflow(valid()))

    @Test fun `UNKNOWN_ACTION rejects actions outside the registry`() =
        assertTrue(codes(valid().with(1) { it.copy(action = "payments.refund") }).contains("UNKNOWN_ACTION"))

    @Test fun `MISSING_INPUT required inputs must be present`() =
        assertTrue(codes(valid().with(2) { it.copy(inputs = it.inputs - "b") }).contains("MISSING_INPUT"))

    @Test fun `BAD_REFERENCE unknown step, output, constant, trigger field`() {
        for (bad in listOf("{{nope.x}}", "{{price.colour}}", "{{const.missing}}", "{{trigger.secret}}")) {
            val w = valid().with(3) { it.copy(inputs = it.inputs + ("text" to str("Hello $bad"))) }
            assertTrue(bad, codes(w).contains("BAD_REFERENCE"))
        }
    }

    @Test fun `BAD_REFERENCE depends_on must name a step`() =
        assertTrue(codes(valid().with(4) { it.copy(dependsOn = listOf("ghost")) }).contains("BAD_REFERENCE"))

    @Test fun `DUPLICATE_STEP_ID`() = assertTrue(codes(valid().with(2) { it.copy(id = "price") }).contains("DUPLICATE_STEP_ID"))

    @Test fun `APPROVAL_REQUIRED message send without requires_approval`() =
        assertEquals(listOf("APPROVAL_REQUIRED"), codes(valid().with(4) { it.copy(requiresApproval = false) }))

    @Test fun `TYPE_MISMATCH string for number, bad schema types, non-numeric literal`() {
        assertTrue(codes(valid().with(2) { it.copy(inputs = it.inputs + ("a" to str("{{extract.product}}"))) }).contains("TYPE_MISMATCH"))
        assertTrue(codes(valid().with(0) { it.copy(inputs = it.inputs + ("schema" to jsonOf("product" to js("colour")))) }).contains("TYPE_MISMATCH"))
        assertTrue(codes(valid().with(2) { it.copy(inputs = it.inputs + ("b" to str("abc"))) }).contains("TYPE_MISMATCH"))
    }

    @Test fun `CYCLE detected through depends_on and references`() {
        val w = valid().with(1) { it.copy(dependsOn = listOf("total")) }
        assertTrue(codes(w).contains("CYCLE"))
        assertEquals(listOf("price", "total", "price"), findCycle(w))
    }

    @Test fun `UNUSED_STEP is a warning, not an error`() {
        val w = valid().copy(steps = valid().steps + Step("spare", ActionId.MATH_ADD, "Spare", mapOf("values" to JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(2))))))
        val issues = validateWorkflow(w)
        assertEquals(1, issues.size)
        assertEquals(Triple("UNUSED_STEP", "warning", "spare"), Triple(issues[0].code, issues[0].severity, issues[0].stepId))
    }

    @Test fun `topoLevels groups independent steps into the same level`() =
        assertEquals(listOf(listOf("extract"), listOf("price"), listOf("total"), listOf("prepare"), listOf("send")), topoLevels(valid()))

    @Test fun `topoLevels runs siblings in parallel`() {
        val w = valid().copy(steps = valid().steps + Step("gen", ActionId.ID_GENERATE, "ID", mapOf("prefix" to str("INV-")), listOf("extract")))
        assertEquals(listOf("price", "gen"), topoLevels(w)[1])
    }

    @Test fun `topoLevels puts steps caught in a cycle in a final level`() {
        val levels = topoLevels(valid().with(1) { it.copy(dependsOn = listOf("total")) })
        assertEquals(listOf("extract"), levels[0])
        assertEquals(listOf("price", "total", "prepare", "send"), levels.last())
    }

    @Test fun `dependencies merge depends_on and references`() =
        assertEquals(mapOf("extract" to emptySet(), "price" to setOf("extract"), "total" to setOf("extract", "price"),
            "prepare" to setOf("extract", "total"), "send" to setOf("prepare")), dependencies(valid()))

    @Test fun `template keeps the type of an exact reference and interpolates the rest`() {
        val outputs = mapOf("q" to JsonPrimitive(3), "name" to JsonPrimitive("Priya"))
        val lookup = { r: Ref -> outputs[r.path[0]] }
        assertEquals(JsonPrimitive(3), resolveValue(str("{{x.q}}"), lookup))
        assertEquals(JsonPrimitive("Hi Priya, 3 items"), resolveValue(str("Hi {{ x.name }}, {{x.q}} items"), lookup))
        assertEquals(kotlinx.serialization.json.JsonNull, resolveValue(str("{{x.none}}"), lookup))
    }

    @Test fun `idempotency key is a SHA-256 over canonical inputs (key order does not matter)`() {
        val a = idempotencyKey("wf", 1, "s", jsonOf("b" to JsonPrimitive(2), "a" to JsonPrimitive(1.0)))
        val b = idempotencyKey("wf", 1, "s", jsonOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2)))
        assertEquals(a, b)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(a))
        assertTrue(a != idempotencyKey("wf", 2, "s", jsonOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2))))
    }
}
