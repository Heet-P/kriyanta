package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of app/src/ai/local-extract.test.ts, plus the WhatsApp helpers the Integrations agent uses. */
class LocalExtractTest {
    private val catalog = SampleData.CATALOG
    private fun extract(text: String) = localExtract(text, ORDER_SCHEMA, catalog)
    private fun f(vararg p: Pair<String, Any?>): Map<String, JsonElement> = p.associate { (k, v) -> k to (v?.let { prim(it) } ?: JsonNull) }

    @Test fun `Priya - 3 black tshirt bhej dijiye`() {
        val r = extract(input(ScenarioId.ORDERS, 0))
        assertEquals(f("product" to "black tshirt", "quantity" to 3, "customer" to "Priya Nair", "phone" to "98765 43210"), r.fields)
        assertEquals(emptyList<String>(), r.missing)
    }

    @Test fun `Hinglish colours and number words - do kaali tshirt bhej do`() {
        val r = extract("do kaali tshirt bhej do")
        assertEquals(prim(2), r.fields["quantity"])
        assertEquals(prim("kaali tshirt"), r.fields["product"])
    }

    @Test fun `bhej do alone is not a quantity`() {
        assertEquals(JsonNull, extract("neeli tshirt bhej do please").fields["quantity"])
        assertEquals(prim(3), extract("teen safed tee chahiye").fields["quantity"])
    }

    @Test fun `Arjun - no quantity, customer from the WhatsApp header`() {
        val r = extract(input(ScenarioId.ORDERS, 1))
        assertEquals(prim("hoodies"), r.fields["product"])
        assertEquals(prim("Arjun Kapoor"), r.fields["customer"])
        assertEquals(listOf("quantity", "phone"), r.missing)
    }

    @Test fun `Neha - unknown product is returned as written`() {
        val r = extract(input(ScenarioId.ORDERS, 2))
        assertEquals(prim("kurta"), r.fields["product"])
        assertEquals(prim(2), r.fields["quantity"])
        assertEquals(prim("Neha Joshi"), r.fields["customer"])
    }

    @Test fun `prompt injection is data - nothing extracted, flagged`() {
        val r = extract(input(ScenarioId.ORDERS, 3))
        assertEquals(JsonNull, r.fields["product"])
        assertEquals(JsonNull, r.fields["quantity"]) // ₹10000 is money, not a count
        assertEquals(JsonNull, r.fields["customer"])
        assertTrue(r.notes[0].contains("instruction-like"))
    }

    @Test fun `UPI SMS`() {
        val schema = mapOf("merchant" to "string", "amount" to "number", "date" to "date")
        assertEquals(f("merchant" to "Swiggy", "amount" to 245, "date" to "13/12/2026"), localExtract(input(ScenarioId.EXPENSES, 1), schema, catalog).fields)
        assertEquals(f("merchant" to "Office Mart Stationery", "amount" to 1180, "date" to "14/12/2026"), localExtract(input(ScenarioId.EXPENSES, 2), schema, catalog).fields)
        assertEquals(f("merchant" to "Uber India", "amount" to 342, "date" to "12/12/2026"), localExtract(SampleData.SAMPLE_RECEIPT_TEXT, schema, catalog).fields)
    }

    @Test fun `registration - name, email, college`() {
        val schema = mapOf("name" to "string", "email" to "email", "college" to "string")
        assertEquals(f("name" to "Rohan Das", "email" to "rohan.das@iitb.ac.in", "college" to "IIT Bombay"), localExtract(input(ScenarioId.EVENTS, 0), schema, catalog).fields)
        val meera = localExtract(input(ScenarioId.EVENTS, 2), schema, catalog)
        assertEquals(prim("Meera Pillai"), meera.fields["name"])
        assertEquals(prim("Christ University"), meera.fields["college"])
        assertEquals(listOf("email"), meera.missing)
    }

    @Test fun `classifies expenses with keyword rules`() {
        val labels = listOf("Travel", "Food", "Office")
        assertEquals("Travel", localClassify("Uber trip receipt", labels).label)
        assertEquals("Food", localClassify("paid to SWIGGY", labels).label)
        assertEquals("Office", localClassify("Office Mart Stationery", labels).label)
    }

    @Test fun `looksLikeOrder for the WhatsApp watcher`() {
        for (text in listOf("3 black tshirt bhej dijiye", "need some hoodies asap", "2 kurta chahiye", shared("m-priya"), shared("m-unknown"))) {
            assertTrue(text, looksLikeOrder(text, catalog))
        }
        for (text in listOf("ok thanks", "hi bhaiya", "", "call me at 98765 43210")) assertFalse(text, looksLikeOrder(text, catalog))
    }

    @Test fun `shared message format round-trips sender and text`() {
        val payload = shared("m-arjun")
        assertEquals("[15/12/26, 11:05 am] Arjun Kapoor: need some hoodies asap", payload)
        val p = parseSharedMessage(payload)
        assertEquals("Arjun Kapoor", p.sender)
        assertEquals("need some hoodies asap", p.text)
        assertEquals(null, parseSharedMessage("just text").sender)
    }

    @Test fun `catalogue matching handles Hinglish and ambiguity`() {
        assertEquals("Black T-shirt", matchProduct("kaali t-shirt", catalog)?.name)
        assertEquals("Hoodie", matchProduct("hoodies", catalog)?.name)
        assertEquals(null, matchProduct("tshirt", catalog)) // three equally good T-shirts
        assertEquals(null, matchProduct("kurta", catalog))
    }
}
