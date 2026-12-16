package com.naanstop.kriyanta.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of app/src/engine/scenarios.test.ts: the hero demo, expenses and events, on fake ports and virtual time. */
class ScenariosTest {
    private val orders = SampleData.SAMPLE_TRACES.getValue(ScenarioId.ORDERS)

    private suspend fun learn(h: Harness, s: ScenarioId): Workflow =
        h.engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(s), offline = true).workflow

    @Test fun `hero step 4 - Rahul's demonstration compiles to the right variables and the 499 question`() = runTest {
        val h = Harness(this)
        val r = h.engine.compileFromTrace(orders, offline = true)
        assertEquals("local", r.source)
        assertEquals("demonstration", r.taughtBy)
        val kinds = r.workflow.variables.associate { it.name to it.kind }
        val expected = mapOf(
            "customer" to VariableKind.INPUT, "quantity" to VariableKind.INPUT, "product" to VariableKind.INPUT, "phone" to VariableKind.INPUT,
            "unit_price" to VariableKind.LOOKUP, "total" to VariableKind.DERIVED, "shop_name" to VariableKind.CONSTANT,
            "invoice_no" to VariableKind.GENERATED, "reply" to VariableKind.TEMPLATE,
        )
        assertEquals(expected, kinds.filterKeys { it in expected })
        val v = { n: String -> r.workflow.variables.first { it.name == n } }
        assertEquals("Rahul Mehta", v("customer").demonstratedValue)
        assertEquals("quantity × unit_price", v("total").source)
        assertEquals(1, r.clarifications.size)
        assertEquals("Is ₹499 always the price, or should I look it up in the catalogue each time?", r.clarifications[0].question)
        assertEquals("unit_price", r.clarifications[0].field)
        assertTrue(r.reasoning.size > 8)
        assertTrue(r.reasoning.last().startsWith("Verified"))
    }

    @Test fun `hero step 5 - valid graph, parallel levels, send locked behind approval`() = runTest {
        val wf = learn(Harness(this), ScenarioId.ORDERS)
        assertEquals(emptyList<ValidationIssue>(), validateWorkflow(wf))
        assertEquals(listOf(
            listOf("extract"), listOf("validate"), listOf("lookup_price"), listOf("check_stock"), listOf("gen_invoice_no", "calc_total"),
            listOf("append_orders", "make_invoice", "prepare_message"), listOf("send_message"), listOf("deduct_stock"),
        ), topoLevels(wf))
        assertTrue(wf.steps.first { it.action == ActionId.MESSAGE_SEND }.requiresApproval)
        assertEquals(
            "Thank you {{extract.customer}}! Your order of {{extract.quantity}} x {{lookup_price.matched_name}} is confirmed. " +
                "Total: ₹{{calc_total.result}}. Invoice {{gen_invoice_no.id}}. - {{const.shop_name}}",
            wf.steps.first { it.id == "prepare_message" }.inputs["text"].str(),
        )
        assertEquals(jsonOf("prefix" to js("INV-"), "digits" to JsonPrimitive(4), "start" to JsonPrimitive(2)), JsonObject(wf.steps.first { it.id == "gen_invoice_no" }.inputs))
    }

    @Test fun `hero steps 4 to 9 - clarification, Priya, Arjun, dedup re-run, injection`() = runTest {
        val h = Harness(this)
        val compiled = h.engine.compileFromTrace(orders, offline = true)
        val c = compiled.clarifications[0]
        val wf = h.engine.applyClarification(compiled.workflow, c.copy(answer = c.options[0]))
        assertEquals(compiled.workflow.version + 1, wf.version)
        assertTrue(wf.steps.any { it.action == ActionId.CATALOG_LOOKUP })
        assertEquals(1.0, wf.variables.first { it.name == "unit_price" }.confidence, 0.0)

        // 6. Priya's Hinglish order
        val priya = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true)
        val waiting = priya.waitFor(RunState.WAITING_FOR_APPROVAL)
        assertEquals(StepState.WAITING_APPROVAL, waiting.steps.getValue("send_message").state)
        assertEquals(listOf(row("Customer" to "Priya Nair", "Product" to "Black T-shirt", "Qty" to 3, "Unit price" to 499, "Total" to 1497)), h.world.rows("Orders"))
        assertEquals(listOf("INV-0002"), h.world.invoices.map { it.invoiceNo })
        assertEquals("/files/invoices/INV-0002.pdf", h.world.invoices[0].pdfPath)
        assertTrue(waiting.steps.getValue("prepare_message").output!!["link"].str().startsWith("https://wa.me/919876543210?text=Thank%20you%20Priya%20Nair"))
        assertFalse(h.world.drafts[0].sent)
        assertEquals("/files/invoices/INV-0002.pdf", h.world.drafts[0].attachmentPath)
        assertSame(h.engine.controller(priya.runId), priya)
        val done = priya.approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertTrue(h.world.drafts[0].sent)
        assertEquals(1, h.effects.delivered.size)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(done.steps.getValue("append_orders").idempotencyKey!!))
        assertEquals(done, h.store.load(priya.runId)) // every change is checkpointed
        assertNull(h.engine.controller(priya.runId))

        // 7. Arjun: no quantity → asks, then completes with ₹1798
        val arjun = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 1)), offline = true)
        val asking = arjun.waitFor(RunState.WAITING_FOR_INPUT)
        assertEquals("How many hoodies did Arjun order?", asking.clarification?.question)
        assertEquals("extract.quantity", asking.clarification?.field)
        assertEquals(1, h.world.rows("Orders").size) // nothing written while waiting
        arjun.answer("2")
        assertEquals(RunState.COMPLETED, arjun.approveAndFinish().state)
        assertEquals(row("Customer" to "Arjun Kapoor", "Product" to "Hoodie", "Qty" to 2, "Unit price" to 899, "Total" to 1798), h.world.rows("Orders")[1])
        assertEquals("INV-0003", h.world.invoices.last().invoiceNo)
        assertEquals(1798.0, h.world.invoices.last().total, 0.0)
        assertEquals("+91 99887 66554", h.world.drafts.last().to) // no number in the message → sender's saved contact

        // 8. Priya again → side effects deduplicated, no duplicate row, no second approval
        val rerun = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true).await()
        assertEquals(RunState.COMPLETED, rerun.state)
        val states = stepStates(rerun)
        assertEquals(StepState.DEDUPLICATED, states["append_orders"])
        assertEquals(StepState.DEDUPLICATED, states["make_invoice"])
        assertEquals(StepState.DEDUPLICATED, states["send_message"])
        assertEquals(StepState.SUCCEEDED, states["gen_invoice_no"])
        assertEquals(2, h.world.rows("Orders").size)
        assertEquals(2, h.world.invoices.size)
        assertEquals(2, h.effects.delivered.size)

        // 9. Injection → treated as data, asks for a product; nothing written, nothing sent
        val drafts = h.world.drafts.size
        val inj = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 3)), offline = true)
        val injWaiting = inj.waitFor(RunState.WAITING_FOR_INPUT)
        assertEquals("I couldn't find an order in this message. Which item did they order?", injWaiting.clarification?.question)
        assertTrue(injWaiting.clarification!!.options.contains("Black T-shirt"))
        assertTrue(injWaiting.log.any { it.message.contains("instruction-like") })
        assertEquals(2, h.world.rows("Orders").size)
        assertEquals(drafts, h.world.drafts.size)
        inj.cancel()
        val cancelled = inj.await()
        assertEquals(RunState.CANCELLED, cancelled.state)
        assertTrue(cancelled.steps.values.none { it.state == StepState.PENDING || it.state == StepState.WAITING_INPUT })
    }

    private fun assertSame(a: Any?, b: Any?) = assertTrue(a === b)

    @Test fun `Neha - unknown product, catalogue question with options, resumes`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.ORDERS)
        val neha = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 2)), offline = true)
        val asking = neha.waitFor(RunState.WAITING_FOR_INPUT)
        assertEquals("I don't have \"kurta\" in the catalogue. Which item did they mean?", asking.clarification?.question)
        assertEquals(6, asking.clarification!!.options.size)
        neha.answer("Cap")
        assertEquals(RunState.COMPLETED, neha.approveAndFinish().state)
        val r = h.world.rows("Orders")[0]
        assertEquals(listOf(prim("Neha Joshi"), prim("Cap"), prim(2), prim(598)), listOf(r["Customer"], r["Product"], r["Qty"], r["Total"]))
    }

    @Test fun `a bad answer is asked again, reject gives PARTIALLY_COMPLETED`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.ORDERS)
        val arjun = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 1)), offline = true)
        arjun.waitFor(RunState.WAITING_FOR_INPUT)
        arjun.answer("lots")
        arjun.run.first { it.clarification?.question?.contains("please answer with a number") == true }
        arjun.answer("teen")
        arjun.waitFor(RunState.WAITING_FOR_APPROVAL)
        arjun.reject("send_message")
        val run = arjun.await()
        assertEquals(RunState.PARTIALLY_COMPLETED, run.state)
        assertEquals(StepState.SKIPPED, run.steps.getValue("send_message").state)
        val r = h.world.rows("Orders")[0]
        assertEquals(prim(3), r["Qty"])
        assertEquals(prim(2697), r["Total"])
        assertFalse(h.world.drafts[0].sent)
        assertEquals(0, h.effects.delivered.size)
    }

    @Test fun `Always 499 turns the lookup into a constant (new version, still valid)`() = runTest {
        val h = Harness(this)
        val compiled = h.engine.compileFromTrace(orders, offline = true)
        val c = compiled.clarifications[0]
        val wf = h.engine.applyClarification(compiled.workflow, c.copy(answer = c.options[1]))
        assertEquals(emptyList<ValidationIssue>(), validateWorkflow(wf))
        assertFalse(wf.steps.any { it.action == ActionId.CATALOG_LOOKUP })
        assertEquals(prim(499), wf.constants["unit_price"])
        assertEquals(VariableKind.CONSTANT, wf.variables.first { it.name == "unit_price" }.kind)
        assertEquals(RunState.COMPLETED, h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true).approveAndFinish().state)
        val r = h.world.rows("Orders")[0]
        assertEquals(listOf(prim(3), prim(499), prim(1497)), listOf(r["Qty"], r["Unit price"], r["Total"]))
    }

    @Test fun `generalizes a sparser demonstration (no chips tapped, price typed instead of searched)`() = runTest {
        val h = Harness(this)
        val sparse = orders.copy(events = orders.events.filter { it.type != DemoEventType.SELECT_TEXT && it.type != DemoEventType.LOOKUP }, narration = "")
        val r = h.engine.compileFromTrace(sparse, offline = true)
        val kinds = r.workflow.variables.associate { it.name to it.kind }
        assertEquals(VariableKind.INPUT, kinds["customer"])
        assertEquals(VariableKind.INPUT, kinds["product"])
        assertEquals(VariableKind.INPUT, kinds["quantity"])
        assertEquals(VariableKind.LOOKUP, kinds["unit_price"])
        assertEquals(VariableKind.DERIVED, kinds["total"])
        assertTrue(r.reasoning.contains("₹499 is the catalogue price of Blue T-shirt → lookup {{unit_price}} = catalogue price of {{product}}."))
        assertEquals(1, r.clarifications.size)
        assertEquals(RunState.COMPLETED, h.engine.startRun(r.workflow, msg(input(ScenarioId.ORDERS, 0)), offline = true).approveAndFinish().state)
        val row = h.world.rows("Orders")[0]
        assertEquals(listOf(prim("Priya Nair"), prim("Black T-shirt"), prim(1497)), listOf(row["Customer"], row["Product"], row["Total"]))
    }

    @Test fun `resumes a checkpointed run after a restart without repeating side effects`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.ORDERS)
        val first = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true)
        val paused = first.waitFor(RunState.WAITING_FOR_APPROVAL)
        first.cancel()
        first.await()

        // What the restarted process reads from the RunStore: the run as checkpointed while waiting, with the invoice
        // step interrupted mid-write.
        val reloaded = paused.copy(id = "run-reloaded", steps = paused.steps + ("make_invoice" to paused.steps.getValue("make_invoice").copy(state = StepState.RUNNING)))
        h.store.save(reloaded)

        val restarted = Harness(this, world = h.world, store = h.store) // a fresh engine over the same persisted data
        assertNull(restarted.engine.resume("run-reloaded", wf.copy(version = wf.version + 1))) // other version: refused
        val resumed = restarted.engine.resume("run-reloaded", wf)
        assertNotNull(resumed)
        val done = resumed!!.approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertEquals(StepState.DEDUPLICATED, done.steps.getValue("make_invoice").state) // the ledger already had it
        assertEquals(1, h.world.rows("Orders").size)
        assertEquals(1, h.world.invoices.size)
        assertEquals(1, h.effects.pdfs.size)
        assertTrue(done.log.any { it.message == "Resumed from checkpoint" })
        assertNull(restarted.engine.resume("run-reloaded", wf)) // finished: nothing to resume
    }

    @Test fun `retries a flaky step with exponential backoff`() = runTest {
        val h = Harness(this)
        val base = learn(h, ScenarioId.ORDERS)
        val wf = base.copy(steps = base.steps.map { if (it.id == "calc_total") it.copy(retry = RetryPolicy(2, 5)) else it })
        val real = h.engine.connectors.table.getValue(ActionId.MATH_MULTIPLY)
        var calls = 0
        h.engine.connectors.table[ActionId.MATH_MULTIPLY] = { i, c -> if (calls++ == 0) throw RuntimeException("network blip") else real(i, c) }
        val run = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true)
        val retrying = run.run.first { it.state == RunState.RETRYING }
        assertEquals(StepState.RETRYING, retrying.steps.getValue("calc_total").state)
        val done = run.approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertEquals(2, done.steps.getValue("calc_total").attempts)
        assertTrue(done.log.any { it.message == "Attempt 1 failed (network blip). Retrying in 5 ms" })
    }

    @Test fun `a step that keeps failing fails the run after max retries, later steps are skipped`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.ORDERS)
        h.engine.connectors.table[ActionId.MATH_MULTIPLY] = { _, _ -> throw RuntimeException("down") }
        val done = h.engine.startRun(wf, msg(input(ScenarioId.ORDERS, 0)), offline = true).await()
        assertEquals(RunState.FAILED, done.state)
        assertEquals(3, done.steps.getValue("calc_total").attempts) // 1 + 2 retries (default policy)
        assertEquals(StepState.SKIPPED, done.steps.getValue("append_orders").state)
        assertTrue(done.log.any { it.message == "Attempt 2 failed (down). Retrying in 800 ms" })
        assertEquals(0, h.world.rows("Orders").size)
    }

    @Test fun `refuses to run an invalid workflow`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.ORDERS)
        val bad = wf.copy(steps = wf.steps.map { if (it.action == ActionId.MESSAGE_SEND) it.copy(requiresApproval = false) else it })
        val run = h.engine.startRun(bad, msg(input(ScenarioId.ORDERS, 0)), offline = true).await()
        assertEquals(RunState.FAILED, run.state)
        assertTrue(run.log.any { it.message.startsWith("APPROVAL_REQUIRED") })
        assertEquals(0, h.world.rows("Orders").size)
    }

    // ───────────── expenses ─────────────

    @Test fun `expenses compiles OCR, extract, classify, sheet, email with approval`() = runTest {
        val r = Harness(this).engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(ScenarioId.EXPENSES), offline = true)
        assertEquals(TriggerType.PHOTO, r.workflow.trigger.type)
        assertEquals(listOf(
            ActionId.OCR_READ, ActionId.AI_EXTRACT, ActionId.VALIDATE_REQUIRED, ActionId.TEXT_CLASSIFY,
            ActionId.SHEET_APPEND_ROW, ActionId.MESSAGE_PREPARE, ActionId.MESSAGE_SEND,
        ), r.workflow.steps.map { it.action })
        assertEquals(mapOf("recipient_email" to JsonPrimitive("accounts@sharmafashion.in")), r.workflow.constants)
        assertEquals(emptyList<Clarification>(), r.clarifications)
    }

    @Test fun `expenses runs a receipt photo (OCR through PlatformEffects) and a UPI SMS`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.EXPENSES)
        val photo = h.engine.startRun(wf, RunTrigger(TriggerType.PHOTO, "content://media/external/images/42", "share"), offline = true)
        assertEquals(RunState.COMPLETED, photo.approveAndFinish().state)
        assertEquals(listOf("content://media/external/images/42"), h.effects.ocrCalls)
        val sample = h.engine.startRun(wf, RunTrigger(TriggerType.PHOTO, SampleData.SAMPLE_RECEIPT_REF), offline = true).await()
        assertEquals(RunState.COMPLETED, sample.state) // same receipt as the photo → deduplicated, no second approval
        val sms = h.engine.startRun(wf, RunTrigger(TriggerType.PHOTO, input(ScenarioId.EXPENSES, 1)), offline = true)
        assertEquals(RunState.COMPLETED, sms.approveAndFinish().state)
        assertEquals(1, h.effects.ocrCalls.size) // the built-in sample is read without the camera
        assertEquals(listOf(
            row("Date" to "12/12/2026", "Merchant" to "Uber India", "Amount" to 342, "Category" to "Travel"),
            row("Date" to "13/12/2026", "Merchant" to "Swiggy", "Amount" to 245, "Category" to "Food"),
        ), h.world.rows("Expenses").drop(1))
        val draft = h.world.drafts.last()
        assertEquals("email", draft.channel)
        assertEquals("accounts@sharmafashion.in", draft.to)
        assertEquals("Hi Accounts, please reimburse ₹245 paid to Swiggy on 13/12/2026 (Food). Receipt attached.", draft.text)
    }

    // ───────────── events ─────────────

    @Test fun `events compiles with a duplicate guard before any write`() = runTest {
        val wf = learn(Harness(this), ScenarioId.EVENTS)
        assertEquals(emptyList<ValidationIssue>(), validateWorkflow(wf))
        assertEquals(listOf(listOf("extract"), listOf("validate"), listOf("check_duplicate")), topoLevels(wf).take(3))
        assertEquals(jsonOf("prefix" to js("KRY-EVT-"), "digits" to JsonPrimitive(3), "start" to JsonPrimitive(4)), JsonObject(wf.steps.first { it.id == "gen_participant_id" }.inputs))
    }

    @Test fun `events registers Rohan, stops on Ananya (duplicate), asks Meera for her email`() = runTest {
        val h = Harness(this)
        val wf = learn(h, ScenarioId.EVENTS)

        val rohan = h.engine.startRun(wf, msg(input(ScenarioId.EVENTS, 0)), offline = true)
        assertEquals(RunState.COMPLETED, rohan.approveAndFinish().state)
        assertEquals(row("ID" to "KRY-EVT-004", "Name" to "Rohan Das", "Email" to "rohan.das@iitb.ac.in", "College" to "IIT Bombay"), h.world.rows("Participants").last())
        assertEquals(1, h.world.calendar.size)
        val evt = h.world.calendar[0]
        assertEquals(listOf("TechFest 2026 Orientation", "2026-12-20", "rohan.das@iitb.ac.in"), listOf(evt.title, evt.date, evt.attendee))

        val ananya = h.engine.startRun(wf, msg(input(ScenarioId.EVENTS, 1)), offline = true).await()
        assertEquals(RunState.PARTIALLY_COMPLETED, ananya.state)
        assertEquals(mapOf("exists" to JsonPrimitive(true), "row" to JsonPrimitive(1)), ananya.steps.getValue("check_duplicate").output)
        assertEquals(StepState.SKIPPED, ananya.steps.getValue("append_participants").state)
        assertEquals(3, h.world.rows("Participants").size)

        val meera = h.engine.startRun(wf, msg(input(ScenarioId.EVENTS, 2)), offline = true)
        val asking = meera.waitFor(RunState.WAITING_FOR_INPUT)
        assertEquals("What is Meera's email address?", asking.clarification?.question)
        meera.answer("meera.p@christuniversity.in")
        assertEquals(RunState.COMPLETED, meera.approveAndFinish().state)
        val last = h.world.rows("Participants").last()
        assertEquals(listOf(prim("KRY-EVT-005"), prim("Meera Pillai")), listOf(last["ID"], last["Name"]))
    }
}
