package com.naanstop.kriyanta.integrations

import com.naanstop.kriyanta.core.ActionId
import com.naanstop.kriyanta.core.CatalogItem
import com.naanstop.kriyanta.core.Draft
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunState
import com.naanstop.kriyanta.core.RunTrigger
import com.naanstop.kriyanta.core.SampleData
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.Sheet
import com.naanstop.kriyanta.core.Step
import com.naanstop.kriyanta.core.StepRun
import com.naanstop.kriyanta.core.StepState
import com.naanstop.kriyanta.core.TriggerType
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.core.WorkflowTrigger
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderDetectionTest {
    private val catalog: List<CatalogItem> = SampleData.CATALOG

    private fun wf(scenario: ScenarioId = ScenarioId.ORDERS, id: String = "wf-orders", steps: List<Step> = emptyList()) =
        Workflow(id, "Confirm WhatsApp order", 1, scenario, WorkflowTrigger(TriggerType.SHARED_MESSAGE, "WhatsApp order"), steps = steps, createdAt = 0)

    @Test fun `Hinglish orders are orders`() {
        val orders = listOf(
            "3 black tshirt bhej dijiye. Priya Nair",
            "Hello! 3 black tshirt bhej dijiye please. Priya Nair, 98765 43210",
            "need some hoodies asap",
            "Hi bhaiya, mujhe 2 blue T-shirts chahiye. Name: Rahul Mehta, +91 98200 11122",
            "2 kaali tshirt aur ek topi",
        )
        for (t in orders) assertTrue(t, OrderDetection.shouldTrigger(wf(), t, catalog))
        // Not in the catalogue: offered as a possible order, not run.
        assertFalse(OrderDetection.shouldTrigger(wf(), "2 kurta chahiye", catalog))
        assertEquals(OrderDetection.Tier.MAYBE, OrderDetection.tierFor(wf(), "2 kurta chahiye", catalog))
    }

    @Test fun `chit-chat is not an order`() {
        val chat = listOf("ok thanks", "hi", "Bhaiya kal shop khuli hai kya?", "Good morning 🙏", "Payment kar diya", "kab tak aayega?")
        for (t in chat) assertFalse(t, OrderDetection.shouldTrigger(wf(), t, catalog))
    }

    @Test fun `event workflows trigger on registrations, expense workflows never from a notification`() {
        assertTrue(OrderDetection.shouldTrigger(wf(ScenarioId.EVENTS), "Please register me for TechFest", catalog))
        assertFalse(OrderDetection.shouldTrigger(wf(ScenarioId.EVENTS), "3 black tshirt chahiye", catalog))
        assertFalse(OrderDetection.shouldTrigger(wf(ScenarioId.EXPENSES), "3 black tshirt chahiye", catalog))
    }

    private fun run(id: String, payload: String, startedAt: Long, state: RunState = RunState.COMPLETED, wfId: String = "wf-orders") =
        Run(id, wfId, 1, state, RunTrigger(TriggerType.SHARED_MESSAGE, payload, "whatsapp_notification"), emptyMap(), startedAt = startedAt)

    @Test fun `same sender and text again finds the earlier run and its payload`() {
        val first = "[15/12/26, 10:41 am] Priya Nair: 3 black tshirt bhej dijiye"
        val runs = listOf(
            run("r1", first, 1_000),
            run("r2", "[15/12/26, 10:45 am] Arjun Kapoor: need some hoodies asap", 2_000),
            run("r3", "[15/12/26, 10:50 am] Priya Nair: 3 black tshirt bhej dijiye", 3_000, wfId = "other"),
        )
        val now = 10_000L
        assertEquals("r1", OrderDetection.earlierRunFor(runs, "wf-orders", "priya nair", "3 black  tshirt bhej dijiye", now)?.id)
        assertNull(OrderDetection.earlierRunFor(runs, "wf-orders", "Priya Nair", "2 caps", now))
        assertNull(OrderDetection.earlierRunFor(runs, "wf-orders", "Priya Nair", "3 black tshirt bhej dijiye", now + 25 * 3600_000L))
    }

    // ───────────── RunSummary ─────────────

    private val heroWorkflow = wf(steps = listOf(
        Step("extract", ActionId.AI_EXTRACT, "Extract"),
        Step("make_invoice", ActionId.INVOICE_GENERATE, "Generate invoice PDF"),
        Step("prepare_message", ActionId.MESSAGE_PREPARE, "Draft WhatsApp message"),
        Step("send_message", ActionId.MESSAGE_SEND, "Send confirmation", requiresApproval = true),
    ))

    private fun heroRun(state: RunState, sendState: StepState) = Run(
        "run-1", "wf-orders", 1, state,
        RunTrigger(TriggerType.SHARED_MESSAGE, "[15/12/26, 10:41 am] Priya Nair: 3 black tshirt bhej dijiye"),
        steps = mapOf(
            "extract" to StepRun("extract", StepState.SUCCEEDED, output = mapOf(
                "customer" to JsonPrimitive("Priya Nair"), "quantity" to JsonPrimitive(3), "product" to JsonPrimitive("black tshirt"),
            )),
            "make_invoice" to StepRun("make_invoice", StepState.SUCCEEDED, idempotencyKey = "k1", resolvedInputs = mapOf(
                "invoice_no" to JsonPrimitive("INV-0002"), "customer" to JsonPrimitive("Priya Nair"), "total" to JsonPrimitive(1497),
                "items" to JsonArray(listOf(JsonObject(mapOf("name" to JsonPrimitive("Black T-shirt"), "qty" to JsonPrimitive(3), "unit_price" to JsonPrimitive(499))))),
            ), output = mapOf("invoice_no" to JsonPrimitive("INV-0002"))),
            "prepare_message" to StepRun("prepare_message", StepState.SUCCEEDED, output = mapOf(
                "draft_ref" to JsonPrimitive("draft-abc"), "text" to JsonPrimitive("Thank you Priya Nair!"),
            )),
            "send_message" to StepRun("send_message", sendState),
        ),
        startedAt = 0,
    )

    @Test fun `approval summary reads like the lock screen line`() {
        val drafts = listOf(Draft("draft-abc", "98765 43210", "whatsapp", "Thank you Priya Nair! Your order of 3 x Black T-shirt is confirmed."))
        val s = RunSummary.of(heroRun(RunState.WAITING_FOR_APPROVAL, StepState.WAITING_APPROVAL), heroWorkflow, drafts)
        assertEquals("₹1,497 · INV-0002 for Priya Nair", s.headline())
        assertEquals("3 × Black T-shirt · ₹1,497 · INV-0002 for Priya Nair", s.longHeadline())
        assertEquals("Priya", s.firstName)
        assertEquals("98765 43210", s.draftTo)
        assertEquals("whatsapp", s.channel)
        assertTrue(s.draftText!!.startsWith("Thank you Priya Nair! Your order"))
    }

    @Test fun `summary falls back to extract outputs and the payload sender`() {
        val r = Run("r", "wf", 1, RunState.WAITING_FOR_INPUT, RunTrigger(TriggerType.SHARED_MESSAGE, "[15/12/26, 11:05 am] Arjun Kapoor: need some hoodies asap"),
            steps = mapOf("extract" to StepRun("extract", StepState.SUCCEEDED, output = mapOf("product" to JsonPrimitive("Hoodie")))), startedAt = 0)
        val s = RunSummary.of(r, null)
        assertEquals("Arjun Kapoor", s.customer)
        assertEquals("Order from Arjun Kapoor", s.headline())
    }

    @Test fun `a fully deduplicated re-run is recognised`() {
        val dup = heroRun(RunState.COMPLETED, StepState.DEDUPLICATED).let { r ->
            r.copy(steps = r.steps.mapValues { (k, v) -> if (k == "make_invoice") v.copy(state = StepState.DEDUPLICATED) else v })
        }
        assertTrue(dup.allDeduplicated())
        assertFalse(heroRun(RunState.COMPLETED, StepState.SUCCEEDED).copy().let { r ->
            r.copy(steps = r.steps + ("send_message" to StepRun("send_message", StepState.SUCCEEDED, idempotencyKey = "k2")))
        }.allDeduplicated())
    }

    @Test fun `rupees use Indian digit grouping`() {
        assertEquals("₹1,497", Inr.format(1497.0))
        assertEquals("₹1,49,700", Inr.format(149700.0))
        assertEquals("₹12.50", Inr.format(12.5))
        assertEquals("₹999", Inr.format(999.0))
        assertEquals("₹10,00,000", Inr.format(1_000_000.0))
        assertEquals("3", Inr.number(3.0))
    }

    // ───────────── CSV ─────────────

    @Test fun `csv escapes quotes, commas and formula starts`() {
        val sheet = Sheet("Orders", listOf("Customer", "Product", "Total"), listOf(
            mapOf("Customer" to JsonPrimitive("Priya Nair"), "Product" to JsonPrimitive("Black T-shirt"), "Total" to JsonPrimitive(1497)),
            mapOf("Customer" to JsonPrimitive("Rao, \"Dr\""), "Product" to JsonPrimitive("=HYPERLINK(\"x\")")),
            mapOf("Customer" to JsonPrimitive("Refund"), "Total" to JsonPrimitive(-50)),
        ))
        assertEquals(
            "Customer,Product,Total\r\n" +
                "Priya Nair,Black T-shirt,1497\r\n" +
                "\"Rao, \"\"Dr\"\"\",\"'=HYPERLINK(\"\"x\"\")\",\r\n" +
                "Refund,,-50\r\n",
            CsvExport.toCsv(sheet),
        )
    }
}
