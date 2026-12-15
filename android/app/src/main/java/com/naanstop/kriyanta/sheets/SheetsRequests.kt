package com.naanstop.kriyanta.sheets

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Sheets REST v4 URLs and bodies. Pure (no Android, no network), unit-tested. */
object SheetsRequests {
    const val BASE = "https://sheets.googleapis.com/v4/spreadsheets"
    const val SCOPE = "https://www.googleapis.com/auth/spreadsheets"

    private val urlId = Regex("""/spreadsheets/(?:u/\d+/)?d/([A-Za-z0-9_-]{20,})""")
    private val bareId = Regex("""^[A-Za-z0-9_-]{25,}$""")

    /** The spreadsheet id from a pasted Google Sheets link (any /edit, #gid, ?usp variant) or a bare id. */
    fun parseSpreadsheetId(input: String): String? {
        val s = input.trim()
        urlId.find(s)?.let { return it.groupValues[1] }
        return if (bareId.matches(s)) s else null
    }

    fun openUrl(id: String) = "https://docs.google.com/spreadsheets/d/$id/edit"

    /** Body of POST /v4/spreadsheets: one tab per sheet with a bold, frozen header row. */
    fun createBody(title: String, tabs: Map<String, List<String>>): JsonObject = buildJsonObject {
        putJsonObject("properties") { put("title", title) }
        putJsonArray("sheets") {
            tabs.forEach { (tab, columns) ->
                addJsonObject {
                    putJsonObject("properties") {
                        put("title", tab)
                        putJsonObject("gridProperties") { put("frozenRowCount", 1) }
                    }
                    putJsonArray("data") {
                        addJsonObject {
                            put("startRow", 0)
                            put("startColumn", 0)
                            putJsonArray("rowData") {
                                addJsonObject {
                                    putJsonArray("values") {
                                        columns.forEach { c ->
                                            addJsonObject {
                                                putJsonObject("userEnteredValue") { put("stringValue", c) }
                                                putJsonObject("userEnteredFormat") { putJsonObject("textFormat") { put("bold", true) } }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** A1 range for a tab, quoted so names with spaces work: 'Orders'!A1 */
    fun range(tab: String, cells: String = "A1") = "'${tab.replace("'", "''")}'!$cells"

    fun metadataUrl(id: String) = "$BASE/$id?fields=spreadsheetId,properties.title,sheets.properties.title"

    fun appendUrl(id: String, tab: String) =
        "$BASE/$id/values/${encode(range(tab))}:append?valueInputOption=USER_ENTERED&insertDataOption=INSERT_ROWS"

    fun valuesUrl(id: String, range: String) = "$BASE/$id/values/${encode(range)}"

    fun headerWriteUrl(id: String, tab: String) = "${valuesUrl(id, range(tab))}?valueInputOption=RAW"

    fun batchUpdateUrl(id: String) = "$BASE/$id:batchUpdate"

    fun addSheetBody(tab: String): JsonObject = buildJsonObject {
        putJsonArray("requests") {
            addJsonObject {
                putJsonObject("addSheet") {
                    putJsonObject("properties") {
                        put("title", tab)
                        putJsonObject("gridProperties") { put("frozenRowCount", 1) }
                    }
                }
            }
        }
    }

    fun headerBody(columns: List<String>): JsonObject = buildJsonObject {
        putJsonArray("values") { addJsonArray { columns.forEach { add(it) } } }
    }

    /** Body of values:append: one row, ordered by [columns]. Numbers stay numbers; text can never become a formula. */
    fun appendBody(columns: List<String>, row: Map<String, JsonPrimitive>): JsonObject = buildJsonObject {
        putJsonArray("values") {
            addJsonArray {
                columns.forEach { col ->
                    val v = row[col] ?: row.entries.firstOrNull { it.key.equals(col, ignoreCase = true) }?.value
                    add(cell(v))
                }
            }
        }
    }

    /**
     * One cell for USER_ENTERED input. Customer text is untrusted: a leading = + - @ would make Sheets evaluate it
     * as a formula (e.g. =IMPORTXML(...)), so such text is prefixed with ' which Sheets shows as plain text.
     */
    fun cell(v: JsonPrimitive?): JsonPrimitive {
        if (v == null || v.contentOrNull == null) return JsonPrimitive("")
        if (!v.isString) {
            v.doubleOrNull?.let { return v }
            v.booleanOrNull?.let { return JsonPrimitive(it) }
        }
        val s = v.content
        return JsonPrimitive(if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s)
    }

    /** Tab titles from the metadata response. */
    fun tabTitles(metadata: JsonObject): List<String> =
        (metadata["sheets"] as? JsonArray).orEmpty().mapNotNull { s ->
            ((s as? JsonObject)?.get("properties") as? JsonObject)?.get("title")?.let { (it as? JsonPrimitive)?.contentOrNull }
        }

    /** First row of a values GET ({"values": [["Customer", ...]]}), or empty. */
    fun firstRow(values: JsonObject): List<String> =
        ((values["values"] as? JsonArray)?.firstOrNull() as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** A sentence the shop owner can act on, from an HTTP error of the Sheets API. */
    fun explain(code: Int, body: String): String = when {
        code == 401 -> "Google asked to sign in again."
        code == 403 && (body.contains("SERVICE_DISABLED") || body.contains("has not been used", true) || body.contains("is disabled", true)) ->
            "The Google Sheets API is turned off in the Google Cloud project. Turn it on (docs/GOOGLE_SHEETS_SETUP.md, step 2) and try again."
        code == 403 -> "This Google account can't edit that sheet. Share it with the account, or create a new sheet."
        code == 404 -> "That sheet wasn't found. Check the link, or create a new sheet."
        code == 429 -> "Google Sheets is busy (too many requests). Try again in a minute."
        code >= 500 -> "Google Sheets had a problem ($code). Try again."
        else -> "Google Sheets refused the request ($code)."
    }

    /** Percent-encodes a path segment (RFC 3986 unreserved characters stay). */
    fun encode(s: String): String {
        val out = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) {
                out.append(c.toChar())
            } else out.append('%').append("%02X".format(c))
        }
        return out.toString()
    }
}
