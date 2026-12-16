package com.naanstop.kriyanta.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The AI client side: same inputs as the web, 25 s budget, one repair, friendly fallback. */
class AiCompileTest {
    private val orders = SampleData.SAMPLE_TRACES.getValue(ScenarioId.ORDERS)
    private val timeoutNote = "Gemini took too long to answer, so the on-device compiler built this workflow instead (same checks, no network needed)."

    /** A workflow in Gemini's CompileOutput wire format (step inputs as a JSON string). */
    private fun compileOutput(wf: Workflow, reasoning: List<String> = listOf("I read the demo.")): JsonObject = jsonOf(
        "name" to js(wf.name),
        "trigger" to jsonOf("type" to js(wf.trigger.type.name.lowercase()), "description" to js(wf.trigger.description)),
        "constants" to JsonArray(wf.constants.map { (k, v) -> jsonOf("name" to js(k), "value" to js(v.str())) }),
        "variables" to JsonArray(wf.variables.map { v ->
            jsonOf("name" to js(v.name), "kind" to js(v.kind.name.lowercase()), "type" to js(v.type), "demonstratedValue" to js(v.demonstratedValue),
                "source" to js(v.source), "confidence" to JsonPrimitive(v.confidence), "rationale" to js(v.rationale))
        }),
        "steps" to JsonArray(wf.steps.map { s ->
            jsonOf("id" to js(s.id), "action" to js(s.action), "title" to js(s.title), "inputs_json" to js(JsonObject(s.inputs).toString()),
                "depends_on" to jsonArrayOf(s.dependsOn), "requires_approval" to JsonPrimitive(s.requiresApproval))
        }),
        "clarifications" to JsonArray(listOf(jsonOf("question" to js("Is ₹499 fixed?"), "options" to jsonArrayOf(listOf("Catalogue", "Always ₹499")), "field" to js("unit_price")))),
        "reasoning" to jsonArrayOf(reasoning),
    )

    private suspend fun TestScope.localOrders(): Workflow = Harness(this).engine.compileFromTrace(orders, offline = true).workflow

    @Test fun `Gemini times out - on-device compiler with the friendly note, inside the 25 s budget`() = runTest {
        val ai = FakeAi { _, _, _ -> delay(60_000); error("unreachable") }
        val h = Harness(this, ai)
        val started = testScheduler.currentTime
        val r = h.engine.compileFromTrace(orders)
        assertEquals(GEMINI_BUDGET_MS, testScheduler.currentTime - started)
        assertEquals("local", r.source)
        assertEquals(timeoutNote, r.reasoning[0])
        assertNull(r.model)
        assertFalse(hasErrors(r.issues))

        // Same input JSON as the web's CompileInput.
        val (task, input) = ai.calls.single()
        assertEquals("compile", task)
        input as JsonObject
        val trace = input["trace"] as JsonObject
        assertEquals(js("orders"), trace["scenario"])
        val events = trace["events"] as JsonArray
        assertEquals(orders.events.size, events.size)
        assertEquals(jsonOf("app" to js("chats"), "type" to js("open_app")), events[0])
        assertEquals(js("read_message"), (events[1] as JsonObject)["type"])
        val actions = input["actions"] as JsonArray
        assertEquals(16, actions.size)
        assertEquals(listOf("id", "description", "inputs", "outputs", "sideEffect", "mustApprove"), (actions[0] as JsonObject).keys.toList())
        val context = input["context"] as JsonObject
        assertEquals(js("Sharma Fashion House"), context["shopName"])
        assertEquals(js("Blue T-shirt (₹499)"), (context["catalog"] as JsonArray)[0])
        assertEquals(jsonArrayOf(listOf("Customer", "Product", "Qty", "Unit price", "Total")), (context["sheets"] as JsonObject)["Orders"])
        assertEquals(js("accounts@sharmafashion.in"), context["accountsEmail"])
    }

    @Test fun `AI port errors map to plain reasons`() = runTest {
        suspend fun reasonFor(message: String): String {
            val r = Harness(this, FakeAi { _, _, _ -> throw AiUnavailable(message) }).engine.compileFromTrace(orders)
            return r.reasoning[0]
        }
        assertTrue(reasonFor("GEMINI_API_KEY is not set on the server").startsWith("Gemini is not set up on this server, so"))
        assertTrue(reasonFor("429 RESOURCE_EXHAUSTED").startsWith("Gemini is over its usage limit right now, so"))
        assertTrue(reasonFor("Failed to connect to localhost/127.0.0.1:5173").startsWith("Gemini could not be reached, so"))
        assertTrue(reasonFor("AI timed out after 25s").startsWith("Gemini took too long to answer, so"))
    }

    @Test fun `a valid Gemini answer is used as is (source gemini, version from latestVersion)`() = runTest {
        val local = localOrders()
        val ai = FakeAi { _, _, _ -> AiResponse(compileOutput(local), "gemini-2.5-flash") }
        val world = MemoryWorld()
        val engine = createEngine(world, FakeEffects(), ai, MemoryStore(), backgroundScope, { testScheduler.currentTime },
            latestVersion = { if (it == "wf-orders") 3 else 0 }, latencyMs = 0L..0L)
        val r = engine.compileFromTrace(orders)
        assertEquals("gemini", r.source)
        assertEquals("gemini-2.5-flash", r.model)
        assertEquals(4, r.workflow.version)
        assertEquals(local.steps, r.workflow.steps)
        assertEquals(local.constants, r.workflow.constants)
        assertEquals("clar-unit_price", r.clarifications[0].id)
        assertEquals(listOf("I read the demo."), r.reasoning.dropLast(1))
        assertTrue(r.reasoning.last().startsWith("Verified: 11 steps in 8 levels"))
    }

    @Test fun `an invalid draft gets one repair round-trip with the issues`() = runTest {
        val local = localOrders()
        val broken = local.copy(steps = local.steps.map { if (it.action == ActionId.MESSAGE_SEND) it.copy(requiresApproval = false) else it })
        var n = 0
        val ai = FakeAi { _, _, _ -> AiResponse(compileOutput(if (n++ == 0) broken else local, listOf("draft ${n}")), "gemini-2.5-flash") }
        val r = Harness(this, ai).engine.compileFromTrace(orders)
        assertEquals("gemini", r.source)
        assertEquals(2, ai.calls.size)
        val repair = (ai.calls[1].second as JsonObject)["repair"] as JsonObject
        assertEquals(compileOutput(broken, listOf("draft 1")), repair["previous"])
        assertEquals(js("[send_message] APPROVAL_REQUIRED: Send message leaves the phone and must have requires_approval: true."), (repair["issues"] as JsonArray)[0])
        assertTrue(r.reasoning.contains("The compiler rejected Gemini's first draft (APPROVAL_REQUIRED); I sent the problems back for one repair."))
        assertTrue(r.reasoning.contains("The repaired draft passed verification."))
        assertTrue(r.workflow.steps.first { it.action == ActionId.MESSAGE_SEND }.requiresApproval)
    }

    @Test fun `a draft that stays invalid falls back on-device`() = runTest {
        val local = localOrders()
        val broken = local.copy(steps = local.steps + Step("x", "payments.refund", "Refund"))
        val ai = FakeAi { _, _, _ -> AiResponse(compileOutput(broken), "m") }
        val r = Harness(this, ai).engine.compileFromTrace(orders)
        assertEquals("local", r.source)
        assertEquals(2, ai.calls.size)
        assertEquals("Gemini proposed a workflow that failed verification (repaired draft still had 1 error(s)), so the on-device compiler built this workflow instead (same checks, no network needed).", r.reasoning[0])
    }

    @Test fun `no repair when less than 6 s of the budget is left`() = runTest {
        val local = localOrders()
        val broken = local.copy(steps = local.steps.map { if (it.action == ActionId.MESSAGE_SEND) it.copy(requiresApproval = false) else it })
        val ai = FakeAi { _, _, _ -> delay(20_000); AiResponse(compileOutput(broken), "m") }
        val r = Harness(this, ai).engine.compileFromTrace(orders)
        assertEquals(1, ai.calls.size)
        assertEquals("local", r.source)
        assertTrue(r.reasoning[0].contains("no time was left for a repair"))
    }

    @Test fun `offline or no AI port never calls the network`() = runTest {
        val ai = FakeAi { _, _, _ -> error("must not be called") }
        assertEquals("local", Harness(this, ai).engine.compileFromTrace(orders, offline = true).source)
        assertEquals("local", Harness(this, null).engine.compileFromNarration("order aaye toh sheet mein daalo").source)
        assertTrue(ai.calls.isEmpty())
    }

    @Test fun `compile_narration sends the spoken task`() = runTest {
        val ai = FakeAi { _, _, _ -> throw AiUnavailable("down") }
        val r = Harness(this, ai).engine.compileFromNarration("Jab bhi order aaye sheet mein daalo")
        val (task, input) = ai.calls.single()
        assertEquals("compile_narration", task)
        input as JsonObject
        assertEquals(listOf("narration", "scenario", "actions", "context"), input.keys.toList())
        assertEquals(js("orders"), input["scenario"])
        assertEquals("voice", r.taughtBy)
    }

    // ───────────── run time: extract / classify through the AI port ─────────────

    @Test fun `run-time extract uses Gemini values, type-checked, and falls back on errors`() = runTest {
        val wf = localOrders()
        val ai = FakeAi { task, _, _ ->
            assertEquals("extract", task)
            AiResponse(jsonOf("fields" to jsonOf("product" to js("black tshirt"), "quantity" to js("3"), "customer" to js("Priya Nair"), "phone" to js("not a phone")),
                "missing" to JsonArray(emptyList())), "gemini-2.5-flash")
        }
        val h = Harness(this, ai)
        val run = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)))
        val done = run.approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        val out = done.steps.getValue("extract").output!!
        assertEquals(prim(3), out["quantity"])
        assertEquals(prim("98765 43210"), out["phone"]) // Gemini's bad phone is replaced by what the local parser found
        assertTrue(done.log.any { it.message == "Extracted with Gemini (gemini-2.5-flash)" })

        val failing = Harness(this, FakeAi { _, _, _ -> throw AiUnavailable("down") })
        val done2 = failing.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0))).approveAndFinish()
        assertEquals(RunState.COMPLETED, done2.state)
        assertTrue(done2.log.any { it.message == "Extracted on the device (local parser)" })
    }

    @Test fun `run-time classify takes Gemini's label only when it is one of the labels`() = runTest {
        val wf = Harness(this).engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(ScenarioId.EXPENSES), offline = true).workflow
        val ai = FakeAi { task, input, _ ->
            when (task) {
                "ocr_struct" -> throw AiUnavailable("down")
                "classify" -> {
                    assertEquals(setOf("text", "labels"), (input as JsonObject).keys)
                    AiResponse(jsonOf("label" to js("office"), "confidence" to JsonPrimitive(0.9)), "m")
                }
                else -> error(task)
            }
        }
        val h = Harness(this, ai)
        val done = h.engine.startRun(wf, RunTrigger(TriggerType.PHOTO, input(ScenarioId.EXPENSES, 1))).approveAndFinish()
        assertEquals(prim("Office"), done.steps.getValue("classify_category").output!!["label"])
        assertTrue(done.log.any { it.message == "Classified as Office (Gemini)" })
    }

    // ───────────── teach by screen recording ─────────────

    private fun screenTrace(): DemoTrace {
        val t0 = 1_000_000L
        fun f(i: Int, app: String, text: String, newText: String) = DemoEvent(i + 1, t0 + i * 700L, app, DemoEventType.SCREEN_TEXT, "screen", newText, text)
        val chat = "Priya Nair\nonline\nHello! 3 black tshirt bhej dijiye please. Priya Nair, 98765 43210\n10:41 am"
        val sheet = "Kriyanta - Sharma Fashion House\nOrders\nCustomer Product Qty Unit price Total\nPriya Nair Black T-shirt 3 499 1497"
        val reply = "$chat\nThank you Priya Nair! Your order of 3 x Black T-shirt is confirmed. Total: ₹1497."
        return DemoTrace("trace-screen-1", ScenarioId.ORDERS, t0, listOf(
            f(0, "com.whatsapp", chat, chat),
            f(1, "com.google.android.apps.docs.editors.sheets", sheet, sheet),
            f(2, "com.whatsapp", reply, "Thank you Priya Nair! Your order of 3 x Black T-shirt is confirmed. Total: ₹1497."),
        ))
    }

    @Test fun `compile_screen sends the CAPTURE agent's input shape`() = runTest {
        val local = localOrders()
        val ai = FakeAi { _, _, _ -> AiResponse(compileOutput(local), "gemini-2.5-flash") }
        val r = Harness(this, ai).engine.compileFromTrace(screenTrace())
        assertEquals("gemini", r.source)
        assertEquals("screen", r.taughtBy)
        val (task, input) = ai.calls.single()
        assertEquals("compile_screen", task)
        input as JsonObject
        assertEquals(listOf("frames", "narration", "scenario", "actions", "context"), input.keys.toList())
        val frames = input["frames"] as JsonArray
        assertEquals(3, frames.size)
        val f1 = frames[1] as JsonObject
        assertEquals(listOf("t", "app", "text", "newText"), f1.keys.toList())
        assertEquals(JsonPrimitive(700L), f1["t"])
        assertEquals(js("com.google.android.apps.docs.editors.sheets"), f1["app"])
    }

    @Test fun `screen teach falls back on-device - values carried from WhatsApp into the sheet become inputs`() = runTest {
        val ai = FakeAi { _, _, _ -> throw AiUnavailable("400 BAD_REQUEST unknown task") }
        val h = Harness(this, ai)
        val r = h.engine.compileFromTrace(screenTrace())
        assertEquals("local", r.source)
        assertEquals("screen", r.taughtBy)
        assertEquals("Gemini was unavailable, so the on-device compiler built this workflow instead (same checks, no network needed).", r.reasoning[0])
        assertFalse(hasErrors(r.issues))
        assertEquals(listOf(
            ActionId.AI_EXTRACT, ActionId.VALIDATE_REQUIRED, ActionId.CATALOG_LOOKUP, ActionId.STOCK_CHECK, ActionId.MATH_MULTIPLY,
            ActionId.SHEET_APPEND_ROW, ActionId.MESSAGE_PREPARE, ActionId.MESSAGE_SEND, ActionId.STOCK_DEDUCT,
        ), r.workflow.steps.map { it.action })
        val v = r.workflow.variables.associateBy { it.name }
        assertEquals("Priya Nair", v.getValue("customer").demonstratedValue)
        assertEquals("3", v.getValue("quantity").demonstratedValue)
        assertEquals(0.9, v.getValue("product").confidence, 0.0) // seen again in the sheet
        assertTrue(r.reasoning.any { it.startsWith("Values from the message that reappeared on later screens:") })
        assertEquals(emptyList<Clarification>(), r.clarifications) // the sheet was named from what was seen

        val run = h.engine.startRun(r.workflow, msg(input(ScenarioId.ORDERS, 1)), offline = true)
        run.waitFor(RunState.WAITING_FOR_INPUT)
        run.answer("2")
        assertEquals(RunState.COMPLETED, run.approveAndFinish().state)
        assertEquals(row("Customer" to "Arjun Kapoor", "Product" to "Hoodie", "Qty" to 2, "Unit price" to 899, "Total" to 1798), h.world.rows("Orders").last())
    }

    @Suppress("unused") private fun JsonElement.o() = this as JsonObject
}
