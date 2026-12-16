package com.naanstop.kriyanta.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A shop must not confirm or bill items it does not have. Priya's sample order asks for 3 Black T-shirts (TS-BLK). */
class StockTest {
    private val priya = input(ScenarioId.ORDERS, 0)

    private suspend fun TestScope.orders(h: Harness): Workflow =
        h.engine.compileFromTrace(SampleData.SAMPLE_TRACES.getValue(ScenarioId.ORDERS), offline = true).workflow

    private fun ancestors(wf: Workflow, id: String): Set<String> {
        val deps = dependencies(wf)
        val seen = mutableSetOf<String>()
        val todo = ArrayDeque(deps[id] ?: emptySet())
        while (todo.isNotEmpty()) { val d = todo.removeFirst(); if (seen.add(d)) todo.addAll(deps[d] ?: emptySet()) }
        return seen
    }

    @Test fun `the compiler puts a stock check before every write and takes stock off after the send`() = runTest {
        val wf = orders(Harness(this))
        val check = wf.steps.single { it.action == ActionId.STOCK_CHECK }
        val deduct = wf.steps.single { it.action == ActionId.STOCK_DEDUCT }
        assertEquals(JsonPrimitive("{{lookup_price.sku}}"), check.inputs["sku"])
        assertEquals(check.inputs["quantity"], deduct.inputs["quantity"])
        for (s in wf.steps.filter { Registry.ACTIONS.getValue(it.action).sideEffect || it.action == ActionId.MATH_MULTIPLY }) {
            if (s.id != deduct.id) assertTrue("${s.id} must wait for the stock check", check.id in ancestors(wf, s.id))
        }
        assertTrue(wf.steps.single { it.action == ActionId.MESSAGE_SEND }.id in ancestors(wf, deduct.id))
        assertTrue(validateWorkflow(wf).none { it.severity == "error" })
        assertEquals(wf, withStockGuards(wf)) // adding guards twice changes nothing
    }

    @Test fun `voice-taught order workflows get the same guards`() = runTest {
        val r = Harness(this).engine.compileFromNarration(SampleData.ORDERS_NARRATION, ScenarioId.ORDERS, offline = true)
        assertTrue(r.workflow.steps.any { it.action == ActionId.STOCK_CHECK })
        assertTrue(r.workflow.steps.any { it.action == ActionId.STOCK_DEDUCT })
        assertTrue(r.reasoning.any { it.startsWith("Added a stock check") })
    }

    @Test fun `enough stock - the order goes through and the stock goes down once`() = runTest {
        val h = Harness(this)
        val wf = orders(h)
        val done = h.engine.startRun(wf, msg(priya)).approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertEquals(9, h.world.stock["TS-BLK"])
        assertTrue(done.log.any { it.message == "Black T-shirt: 12 in stock, 3 needed" })
        assertTrue(done.log.any { it.message == "Black T-shirt: stock 12 → 9" })

        // The same order message again: nothing is repeated, stock included.
        val again = h.engine.startRun(wf, msg(priya)).await()
        assertEquals(StepState.DEDUPLICATED, again.steps.getValue("deduct_stock").state)
        assertEquals(9, h.world.stock["TS-BLK"])
    }

    @Test fun `short stock - the run asks, and the smaller quantity flows into the total, bill and stock`() = runTest {
        val h = Harness(this)
        h.world.stock["TS-BLK"] = 2
        val run = h.engine.startRun(orders(h), msg(priya))
        val asked = run.waitFor(RunState.WAITING_FOR_INPUT)
        assertEquals("Only 2 Black T-shirt left, but the order asks for 3. How many should go out?", asked.clarification!!.question)
        assertEquals(listOf("2"), asked.clarification!!.options)
        assertTrue(h.world.rows("Orders").isEmpty()) // nothing written while waiting
        run.answer("2")
        val done = run.approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertEquals(998.0, h.world.invoices.single().total, 0.0)
        assertEquals(0, h.world.stock["TS-BLK"])
        assertTrue(done.log.any { it.message == "Black T-shirt is now out of stock" })
    }

    @Test fun `out of stock - nothing is recorded, billed or sent`() = runTest {
        val h = Harness(this)
        h.world.stock["TS-BLK"] = 0
        val done = h.engine.startRun(orders(h), msg(priya)).await()
        assertEquals(RunState.PARTIALLY_COMPLETED, done.state)
        assertTrue(h.world.rows("Orders").isEmpty())
        assertTrue(h.world.invoices.isEmpty())
        assertTrue(h.world.drafts.isEmpty())
        assertEquals(StepState.SKIPPED, done.steps.getValue("send_message").state)
        assertTrue(done.log.any { it.message.startsWith("Black T-shirt is out of stock, so nothing was recorded, billed or sent.") })
    }

    @Test fun `a rejected confirmation takes nothing off the stock`() = runTest {
        val h = Harness(this)
        val run = h.engine.startRun(orders(h), msg(priya))
        run.waitFor(RunState.WAITING_FOR_APPROVAL)
        run.reject("send_message")
        val done = run.await()
        assertEquals(StepState.SKIPPED, done.steps.getValue("deduct_stock").state)
        assertEquals(12, h.world.stock["TS-BLK"])
    }

    @Test fun `an item without a stock count is never held back`() = runTest {
        val h = Harness(this)
        h.world.stock["TS-BLK"] = null
        val done = h.engine.startRun(orders(h), msg(priya)).approveAndFinish()
        assertEquals(RunState.COMPLETED, done.state)
        assertNull(h.world.stock["TS-BLK"])
        assertTrue(done.log.any { it.message == "Black T-shirt: stock is not tracked, so it was not checked" })
    }
}
