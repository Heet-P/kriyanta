package com.naanstop.kriyanta.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of app/src/ai/voice.test.ts: teach by voice with the on-device intent compiler. */
class VoiceTest {
    private val hero = "Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo, bhejne se pehle mujhse poochna"

    @Test fun `detects the task family`() {
        assertEquals(ScenarioId.ORDERS, detectScenario(hero))
        assertEquals(ScenarioId.EXPENSES, detectScenario("receipt ki photo se kharcha sheet mein daalo"))
        assertEquals(ScenarioId.EVENTS, detectScenario("registration aaye toh participant sheet mein daalo"))
    }

    @Test fun `the Hinglish orders sentence compiles to the full order flow and runs Priya end to end`() = runTest {
        val h = Harness(this)
        val r = h.engine.compileFromNarration(hero, offline = true)
        assertEquals("local", r.source)
        assertEquals("voice", r.taughtBy)
        assertFalse(hasErrors(validateWorkflow(r.workflow)))
        assertEquals(listOf(
            ActionId.AI_EXTRACT, ActionId.VALIDATE_REQUIRED, ActionId.CATALOG_LOOKUP, ActionId.STOCK_CHECK, ActionId.MATH_MULTIPLY,
            ActionId.SHEET_APPEND_ROW, ActionId.ID_GENERATE, ActionId.INVOICE_GENERATE, ActionId.MESSAGE_PREPARE, ActionId.MESSAGE_SEND,
            ActionId.STOCK_DEDUCT,
        ), r.workflow.steps.map { it.action })
        assertTrue(r.workflow.steps.first { it.action == ActionId.MESSAGE_SEND }.requiresApproval)
        assertTrue(r.reasoning.contains("\"price catalogue se lo\" → catalogue lookup for the price, then total = quantity × price."))
        assertTrue(r.reasoning.any { it.startsWith("\"bhejne se pehle mujhse poochna\" → I wait for your approval") })
        assertTrue(r.workflow.sourceTraceId!!.startsWith("trace-voice-orders-"))

        val sheetQ = r.clarifications.first { it.field == "sheet" }
        assertEquals("Orders", sheetQ.options[0])
        val wf = h.engine.applyClarification(r.workflow, sheetQ.copy(answer = "Orders"))

        val run = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true)
        assertEquals(RunState.COMPLETED, run.approveAndFinish().state)
        assertEquals(listOf(row("Customer" to "Priya Nair", "Product" to "Black T-shirt", "Qty" to 3, "Unit price" to 499, "Total" to 1497)), h.world.rows("Orders"))
        assertEquals(1, h.world.invoices.size)
        assertTrue(h.world.drafts[0].sent)
        assertEquals("whatsapp", h.world.drafts[0].channel)
        assertTrue(h.world.drafts[0].text.startsWith("Thank you Priya Nair! Your order of 3 x Black T-shirt is confirmed. Total: ₹1497. Invoice INV-0001."))
    }

    @Test fun `no bill banao means no invoice step`() = runTest {
        val r = Harness(this).engine.compileFromNarration("Jab bhi order aaye, price catalogue se lo, sheet mein daalo aur WhatsApp pe confirm karo", offline = true)
        val actions = r.workflow.steps.map { it.action }
        assertFalse(ActionId.INVOICE_GENERATE in actions)
        assertFalse(ActionId.ID_GENERATE in actions)
        assertFalse(hasErrors(validateWorkflow(r.workflow)))
        assertFalse(r.workflow.steps.first { it.id == "prepare_message" }.inputs["text"].str().contains("Invoice"))
    }

    @Test fun `the expenses sentence compiles to the expenses flow (draft only, nothing sent)`() = runTest {
        val h = Harness(this)
        val r = h.engine.compileFromNarration("receipt ki photo se kharcha sheet mein daalo aur manager ko email draft karo", offline = true)
        assertEquals(ScenarioId.EXPENSES, r.workflow.scenario)
        assertEquals(TriggerType.PHOTO, r.workflow.trigger.type)
        assertEquals(listOf(ActionId.OCR_READ, ActionId.AI_EXTRACT, ActionId.VALIDATE_REQUIRED, ActionId.SHEET_APPEND_ROW, ActionId.MESSAGE_PREPARE),
            r.workflow.steps.map { it.action })
        assertEquals(listOf("sheet", "recipient_email"), r.clarifications.map { it.field })
        val wf = h.engine.applyClarification(r.workflow, r.clarifications[1].copy(answer = "manager@sharmafashion.in"))
        assertEquals(JsonPrimitive("manager@sharmafashion.in"), wf.constants["recipient_email"])

        val run = h.engine.startRun(wf, RunTrigger(TriggerType.PHOTO, input(ScenarioId.EXPENSES, 1)), offline = true).await()
        assertEquals(RunState.COMPLETED, run.state)
        assertEquals(row("Date" to "13/12/2026", "Merchant" to "Swiggy", "Amount" to 245), h.world.rows("Expenses").last())
        val d = h.world.drafts[0]
        assertEquals(listOf("manager@sharmafashion.in", "email", "false"), listOf(d.to, d.channel, d.sent.toString()))
    }

    @Test fun `events by voice - duplicate check, ID, sheet, confirmation, calendar`() = runTest {
        val h = Harness(this)
        val r = h.engine.compileFromNarration(
            "Registration aaye toh pehle check karo already registered toh nahi, Participants sheet mein daalo, ID do, email pe confirm karo aur calendar invite bhejo",
            offline = true,
        )
        assertEquals(listOf(
            ActionId.AI_EXTRACT, ActionId.VALIDATE_REQUIRED, ActionId.SHEET_FIND_DUPLICATE, ActionId.ID_GENERATE, ActionId.SHEET_APPEND_ROW,
            ActionId.MESSAGE_PREPARE, ActionId.MESSAGE_SEND, ActionId.CALENDAR_CREATE_EVENT,
        ), r.workflow.steps.map { it.action })
        assertEquals(emptyList<Clarification>(), r.clarifications) // the sheet was named
        val rohan = h.engine.startRun(r.workflow, msg(input(ScenarioId.EVENTS, 0)), offline = true)
        assertEquals(RunState.COMPLETED, rohan.approveAndFinish().state)
        assertEquals(row("ID" to "KRY-EVT-003", "Name" to "Rohan Das", "Email" to "rohan.das@iitb.ac.in", "College" to "IIT Bombay"), h.world.rows("Participants").last())
    }

    @Test fun `an empty narration is refused with a hint`() = runTest {
        val e = runCatching { Harness(this).engine.compileFromNarration("   ", offline = true) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }
}
