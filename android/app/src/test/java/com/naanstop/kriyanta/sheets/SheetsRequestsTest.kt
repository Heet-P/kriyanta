package com.naanstop.kriyanta.sheets

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetsRequestsTest {
    private val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-xyz"

    @Test fun `sheet id comes out of any pasted link, or a bare id`() {
        assertEquals(id, SheetsRequests.parseSpreadsheetId("https://docs.google.com/spreadsheets/d/$id/edit#gid=0"))
        assertEquals(id, SheetsRequests.parseSpreadsheetId("  https://docs.google.com/spreadsheets/d/$id/edit?usp=sharing "))
        assertEquals(id, SheetsRequests.parseSpreadsheetId("https://docs.google.com/spreadsheets/u/1/d/$id"))
        assertEquals(id, SheetsRequests.parseSpreadsheetId(id))
        assertNull(SheetsRequests.parseSpreadsheetId("https://docs.google.com/document/x"))
        assertNull(SheetsRequests.parseSpreadsheetId("hello"))
    }

    @Test fun `append URL quotes and encodes the tab`() {
        assertEquals(
            "https://sheets.googleapis.com/v4/spreadsheets/$id/values/%27Orders%27%21A1:append?valueInputOption=USER_ENTERED&insertDataOption=INSERT_ROWS",
            SheetsRequests.appendUrl(id, "Orders"),
        )
        assertEquals("'Bob''s Orders'!1:1", SheetsRequests.range("Bob's Orders", "1:1"))
        assertEquals("%27My%20Tab%27%21A1", SheetsRequests.encode(SheetsRequests.range("My Tab")))
    }

    @Test fun `append body follows the column order, keeps numbers, neutralises formulas`() {
        val body = SheetsRequests.appendBody(
            listOf("Customer", "Product", "Qty", "Unit price", "Total", "Note"),
            mapOf(
                "Customer" to JsonPrimitive("=IMPORTXML(\"http://evil\")"),
                "Product" to JsonPrimitive("Black T-shirt"),
                "Qty" to JsonPrimitive(3),
                "unit price" to JsonPrimitive(499.0),
                "Total" to JsonPrimitive(1497),
            ),
        )
        assertEquals(
            """{"values":[["'=IMPORTXML(\"http://evil\")","Black T-shirt",3,499.0,1497,""]]}""",
            body.toString(),
        )
        assertEquals(JsonPrimitive("'+91 98765 43210"), SheetsRequests.cell(JsonPrimitive("+91 98765 43210")))
        assertEquals(JsonPrimitive(true), SheetsRequests.cell(JsonPrimitive(true)))
    }

    @Test fun `create body has one tab per sheet with a bold frozen header`() {
        val body = SheetsRequests.createBody("Kriyanta – Sharma Fashion House", linkedMapOf(
            "Orders" to listOf("Customer", "Product", "Qty", "Unit price", "Total"),
            "Expenses" to listOf("Date", "Merchant", "Amount", "Category"),
        ))
        assertEquals("Kriyanta – Sharma Fashion House", body["properties"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        val sheets = body["sheets"]!!.jsonArray
        assertEquals(2, sheets.size)
        val orders = sheets[0].jsonObject
        assertEquals("Orders", orders["properties"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("1", orders["properties"]!!.jsonObject["gridProperties"]!!.jsonObject["frozenRowCount"]!!.jsonPrimitive.content)
        val header = orders["data"]!!.jsonArray[0].jsonObject["rowData"]!!.jsonArray[0].jsonObject["values"]!!.jsonArray
        assertEquals(listOf("Customer", "Product", "Qty", "Unit price", "Total"),
            header.map { it.jsonObject["userEnteredValue"]!!.jsonObject["stringValue"]!!.jsonPrimitive.content })
    }

    @Test fun `responses are read and errors explained`() {
        val meta = Json.parseToJsonElement("""{"spreadsheetId":"x","properties":{"title":"T"},"sheets":[{"properties":{"title":"Orders"}},{"properties":{"title":"Sheet1"}}]}""").jsonObject
        assertEquals(listOf("Orders", "Sheet1"), SheetsRequests.tabTitles(meta))
        assertEquals(listOf("Customer", "Qty"), SheetsRequests.firstRow(Json.parseToJsonElement("""{"values":[["Customer","Qty"]]}""").jsonObject))
        assertEquals(emptyList<String>(), SheetsRequests.firstRow(Json.parseToJsonElement("""{"range":"A1"}""").jsonObject))
        assertTrue(SheetsRequests.explain(403, """{"error":{"status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}""").contains("Sheets API is turned off"))
        assertTrue(SheetsRequests.explain(404, "").contains("wasn't found"))
        assertEquals("https://docs.google.com/spreadsheets/d/$id/edit", SheetsRequests.openUrl(id))
    }
}
