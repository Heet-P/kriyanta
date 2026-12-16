package com.naanstop.kriyanta.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model on the phone: used after Gemini (or instead of it offline), before the rules, behind the same checks. */
class DeviceAiTest {
    private val gemma = "Gemma 3 1B"
    private val down = FakeAi { _, _, _ -> throw AiUnavailable("could not connect") }

    private fun extractAnswer() = AiResponse(jsonOf(
        "fields" to jsonOf("product" to js("black tshirt"), "quantity" to js("3"), "customer" to js("Priya Nair"), "phone" to js("98765 43210")),
        "missing" to JsonArray(emptyList()),
    ), gemma)

    @Test fun `offline mode skips Gemini but still uses the model on the phone for extraction`() = runTest {
        val wf = Harness(this).engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(ScenarioId.ORDERS), offline = true).workflow
        val cloud = FakeAi { _, _, _ -> error("offline must not call the cloud") }
        val device = FakeAi { task, _, _ -> assertEquals("extract", task); extractAnswer() }
        val done = Harness(this, cloud, deviceAi = device).engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true).approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertTrue(cloud.calls.isEmpty())
        assertEquals(prim(3), done.steps.getValue("extract").output!!["quantity"])
        assertTrue(done.log.any { it.message == "Extracted on this phone with Gemma 3 1B, no network" })
    }

    @Test fun `when Gemini is unreachable the phone model answers, and when both fail the local parser does`() = runTest {
        val wf = Harness(this).engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(ScenarioId.ORDERS), offline = true).workflow
        val device = FakeAi { _, _, _ -> extractAnswer() }
        val done = Harness(this, down, deviceAi = device).engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0))).approveAndFinish()
        assertEquals(1, down.calls.size)
        assertTrue(done.log.any { it.message.startsWith("Extracted on this phone with Gemma") })

        val both = Harness(this, down, deviceAi = down).engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0))).approveAndFinish()
        assertEquals(RunState.COMPLETED, both.state)
        assertTrue(both.log.any { it.message == "Extracted on the device (local parser)" })
    }

    @Test fun `voice teach offline - the phone model restates, the rule compiler builds, the owner's words are quoted`() = runTest {
        val said = "jab bhi customer kuch mangaye, usko record kar lena"
        val device = FakeAi { task, input, _ ->
            assertEquals("restate", task)
            assertEquals(said, ((input as JsonObject)["narration"]).str())
            AiResponse(jsonOf("instruction" to js("When an order message comes in, add it to the Orders sheet and make a bill.")), gemma)
        }
        val r = Harness(this, deviceAi = device).engine.compileFromNarration(said, ScenarioId.ORDERS, offline = true)
        assertEquals("device", r.source)
        assertEquals(gemma, r.model)
        assertTrue(r.reasoning.first().startsWith("Gemma 3 1B, running on this phone, read that as:"))
        assertTrue(r.reasoning.any { it == "You said: \"$said\"" })
        assertTrue(r.workflow.steps.any { it.action == ActionId.INVOICE_GENERATE })
        assertTrue(validateWorkflow(r.workflow).none { it.severity == "error" })
    }

    @Test fun `voice teach with a failing phone model is the plain rule compiler`() = runTest {
        val r = Harness(this, deviceAi = down).engine.compileFromNarration("order aaye toh sheet mein daalo", ScenarioId.ORDERS, offline = true)
        assertEquals("local", r.source)
        assertNull(r.model)
        assertFalse(r.reasoning.any { it.contains("running on this phone") })
    }
}
