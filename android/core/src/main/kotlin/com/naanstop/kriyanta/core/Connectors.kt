package com.naanstop.kriyanta.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/*
 * One implementation per registry action. Port of app/src/engine/connectors/. Pure connectors run here; side
 * effects go through WorldPort / PlatformEffects.
 */

class ConnectorContext(
    val runId: String,
    val workflow: Workflow,
    val stepId: String,
    /** The raw trigger payload of this run. */
    val trigger: String,
    /** Use only on-device logic (no AiPort calls). */
    val offline: Boolean,
    val run: () -> Run,
    val log: (message: String, level: String) -> Unit,
)

/**
 * What a connector can answer:
 *  - Done: the step produced its output
 *  - NeedsInput: the engine must ask the user; `input` is the path inside the step's inputs the answer fills
 *  - Halt: the step succeeded but the run must stop here safely (e.g. duplicate registration)
 */
sealed class ConnectorResult {
    data class Done(val output: Map<String, JsonElement>) : ConnectorResult()
    data class NeedsInput(val input: String, val question: String, val options: List<String> = emptyList()) : ConnectorResult()
    data class Halt(val output: Map<String, JsonElement>, val reason: String) : ConnectorResult()
}

typealias Connector = suspend (inputs: JsonObject, ctx: ConnectorContext) -> ConnectorResult

/** A failure the engine should not retry (bad input rather than a flaky dependency). */
class PermanentError(message: String) : Exception(message)

private fun done(vararg pairs: Pair<String, JsonElement>) = ConnectorResult.Done(linkedMapOf(*pairs))

internal fun num(v: JsonElement?, name: String): Double {
    v.asNumber()?.let { return it }
    val s = v.str().replace(Regex("[₹,\\s]"), "")
    // JS Number(""): 0; Number(null) → 0 ... the web treats null as "" → 0. Keep that.
    val n = if (s.isEmpty()) 0.0 else s.toDoubleOrNull()
    if (n == null || !n.isFinite()) throw PermanentError("\"$name\" is not a number (${v ?: "undefined"})")
    return n
}

private fun round2(n: Double): Double = (n * 100).roundToLong() / 100.0

/** Ledger key under which id.generate keeps its reservations (hash → id). */
internal const val ID_RESERVATIONS_KEY = "kriyanta:id-reservations"

private val IMAGE_REF = Regex("""^(data:image/|blob:|content://|file://)|\.(png|jpe?g|webp|bmp|gif|heic)(\?.*)?$""", RegexOption.IGNORE_CASE)

internal class Connectors(
    private val world: WorldPort,
    private val effects: PlatformEffects,
    private val ai: AiPort?,
    private val store: RunStore,
    private val clock: () -> Long,
    private val deviceAi: AiPort? = null,
) {
    private val idLock = Mutex()

    val table: MutableMap<String, Connector> = linkedMapOf(
        ActionId.AI_EXTRACT to ::aiExtract,
        ActionId.OCR_READ to ::ocrRead,
        ActionId.VALIDATE_REQUIRED to ::validateRequired,
        ActionId.CATALOG_LOOKUP to ::catalogLookup,
        ActionId.MATH_MULTIPLY to ::multiply,
        ActionId.MATH_ADD to ::add,
        ActionId.TEXT_CLASSIFY to ::aiClassify,
        ActionId.ID_GENERATE to ::generateId,
        ActionId.SHEET_FIND_DUPLICATE to ::findDuplicate,
        ActionId.SHEET_APPEND_ROW to ::appendRow,
        ActionId.INVOICE_GENERATE to ::generateInvoice,
        ActionId.MESSAGE_PREPARE to ::prepareMessage,
        ActionId.MESSAGE_SEND to ::sendMessage,
        ActionId.CALENDAR_CREATE_EVENT to ::createEvent,
        ActionId.STOCK_CHECK to ::checkStock,
        ActionId.STOCK_DEDUCT to ::deductStock,
    )

    // ───────────── AI at run time ─────────────

    private suspend fun aiExtract(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val schemaJson = inputs["schema"] as? JsonObject ?: throw PermanentError("\"schema\" must be {field: type}")
        val schema = schemaJson.mapValues { it.value.str() }
        val fromOcr = ctx.workflow.steps.any { it.action == ActionId.OCR_READ }
        val text = inputs["text"].str()
        val result = extractFields(text, schema, ctx.offline, if (fromOcr) "ocr_struct" else "extract")
        ctx.log(when (result.source) {
            "gemini" -> "Extracted with Gemini (${result.model ?: "flash"})"
            "device" -> "Extracted on this phone with ${result.model ?: "the on-device model"}, no network"
            else -> "Extracted on the device (local parser)"
        }, "info")
        for (note in result.notes) ctx.log(note, "warn")
        val fields = LinkedHashMap(result.fields)
        val missing = fillPhoneFromContacts(text, schema, fields, result.missing) { ctx.log(it, "info") }
        if (missing.isNotEmpty()) ctx.log("Not in the message: ${missing.joinToString(", ")}", "warn")
        fields["missing"] = jsonArrayOf(missing)
        return ConnectorResult.Done(fields)
    }

    /** A message without a number still came from someone: use the sender's saved contact. */
    private fun fillPhoneFromContacts(
        text: String, schema: Map<String, String>, fields: MutableMap<String, JsonElement>, missing: List<String>,
        log: (String) -> Unit,
    ): List<String> {
        val sender = parseSharedMessage(text).sender ?: return missing
        val phone = world.phoneFor(sender) ?: return missing
        return missing.filter { field ->
            if (schema[field] != "phone" && field != "phone") return@filter true
            fields[field] = JsonPrimitive(phone)
            log("$field: not in the message, taken from $sender's saved contact")
            false
        }
    }

    data class ExtractResult(val fields: Map<String, JsonElement>, val missing: List<String>, val notes: List<String>, val source: String, val model: String? = null)

    /** The AI layers to try in order: Gemini (unless offline), then the model on the phone. */
    private fun aiLayers(offline: Boolean): List<Pair<AiPort, String>> =
        listOfNotNull(ai?.takeUnless { offline }?.let { it to "gemini" }, deviceAi?.let { it to "device" })

    /**
     * Gemini first unless offline, then the on-phone model, then the local parser. An AI answer is type-checked and
     * gaps are filled only from what the local parser found.
     */
    suspend fun extractFields(text: String, schema: Map<String, String>, offline: Boolean, task: String = "extract"): ExtractResult {
        val local = localExtract(text, schema, world.catalog())
        val input = jsonOf(
            "text" to js(text),
            "schema" to JsonObject(schema.mapValues { js(it.value) }),
            "catalog" to jsonArrayOf(world.catalog().map { it.name }),
        )
        for ((port, source) in aiLayers(offline)) {
            try {
                val response = withTimeout(EXTRACT_TIMEOUT_MS) { port.call(task, input, EXTRACT_TIMEOUT_MS) }
                val result = response.result as? JsonObject ?: throw AiUnavailable("extract answered without an object")
                val aiFields = result["fields"] as? JsonObject
                val fields = linkedMapOf<String, JsonElement>()
                val missing = mutableListOf<String>()
                for ((field, type) in schema) {
                    val value = coerce(aiFields?.get(field), type) ?: coerce(local.fields[field], type)
                    fields[field] = value ?: JsonNull
                    if (value == null) missing.add(field)
                }
                val injection = (result["injection_suspected"] as? JsonPrimitive)?.content == "true"
                val notes = if (local.notes.isNotEmpty() || injection) listOf(INJECTION_NOTE) else emptyList()
                return ExtractResult(fields, missing, notes, source, response.model)
            } catch (e: TimeoutCancellationException) {
                // next layer
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // next layer
            }
        }
        return ExtractResult(local.fields, local.missing, local.notes, "local")
    }

    private suspend fun aiClassify(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val labels = (inputs["labels"] as? JsonArray)?.map { it.str() }?.filter { it.isNotEmpty() } ?: emptyList()
        if (labels.isEmpty()) throw PermanentError("\"labels\" must be a non-empty list")
        val text = inputs["text"].str()
        var label: String? = null
        var source = "on-device rules"
        for ((port, layer) in aiLayers(ctx.offline)) {
            try {
                val r = withTimeout(EXTRACT_TIMEOUT_MS) {
                    port.call("classify", jsonOf("text" to js(text), "labels" to jsonArrayOf(labels)), EXTRACT_TIMEOUT_MS)
                }
                val said = (r.result as? JsonObject)?.get("label").str()
                label = labels.firstOrNull { it.equals(said, ignoreCase = true) }
                if (label != null) { source = if (layer == "gemini") "Gemini" else "${r.model} on this phone"; break }
            } catch (e: TimeoutCancellationException) {
                // next layer, then on-device rules
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // next layer, then on-device rules
            }
        }
        val chosen = label ?: localClassify(text, labels).label
        ctx.log("Classified as $chosen ($source)", "info")
        return done("label" to js(chosen))
    }

    private suspend fun ocrRead(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val ref = inputs["image_ref"].str().trim()
        if (ref.isEmpty()) throw PermanentError("\"image_ref\" is empty")
        if (ref == SampleData.SAMPLE_RECEIPT_REF) {
            ctx.log("Sample receipt: reading its printed text", "info")
            return done("text" to js(SampleData.SAMPLE_RECEIPT_TEXT))
        }
        if (!IMAGE_REF.containsMatchIn(ref)) {
            ctx.log("Input is already text: no OCR needed", "info")
            return done("text" to js(ref))
        }
        ctx.log("Reading the photo on this device (ML Kit)…", "info")
        val text = effects.ocr(ref).trim()
        if (text.isEmpty()) throw PermanentError("No text found in the photo")
        ctx.log("OCR read ${text.split("\n").size} lines", "info")
        return done("text" to js(text))
    }

    // ───────────── pure, local ─────────────

    private suspend fun validateRequired(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val fields = inputs["fields"] as? JsonObject ?: JsonObject(emptyMap())
        val missing = fields.filter { (_, v) -> v.isJsNull() || (v is JsonPrimitive && v.isString && v.content.isBlank()) }.keys.toList()
        if (missing.isEmpty()) return done("ok" to JsonPrimitive(true), "missing" to JsonArray(emptyList()))
        val field = missing[0]
        val (question, options) = questionFor(field, fields, missing.size > 1)
        return ConnectorResult.NeedsInput("fields.$field", question, options)
    }

    private fun questionFor(field: String, fields: JsonObject, moreMissing: Boolean): Pair<String, List<String>> {
        val nameField = fields.keys.firstOrNull { fieldKind(it) == FieldKind.NAME }
        val who = firstName(nameField?.let { fields[it] })
        val productField = fields.keys.firstOrNull { fieldKind(it) == FieldKind.PRODUCT }
        val product = productField?.let { fields[it].str() } ?: ""
        return when (fieldKind(field)) {
            FieldKind.QUANTITY -> "How many ${plural(product.ifEmpty { "item" })} did ${who ?: "they"} order?" to listOf("1", "2", "3", "5")
            FieldKind.PRODUCT -> {
                val lead = if (moreMissing) "I couldn't find an order in this message. " else ""
                "${lead}Which item did ${who ?: "they"} order?" to world.catalog().map { it.name }
            }
            FieldKind.NAME -> "Who is this from? (their name)" to emptyList()
            FieldKind.EMAIL -> "What is ${if (who != null) "$who's" else "their"} email address?" to emptyList()
            FieldKind.PHONE -> "What is ${if (who != null) "$who's" else "their"} phone number?" to emptyList()
            else -> "What is the ${field.replace('_', ' ')}?" to emptyList()
        }
    }

    private suspend fun catalogLookup(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val query = inputs["product"].str().trim()
        val catalog = world.catalog()
        val options = catalog.map { it.name }
        if (query.isEmpty()) return ConnectorResult.NeedsInput("product", "Which item is this order for?", options)
        val exact = catalog.firstOrNull { it.name.equals(query, ignoreCase = true) }
        val matches = if (exact != null) listOf(ProductMatch(exact, 1.0)) else matchProducts(query, catalog)
        val best = matches.getOrNull(0)
        val second = matches.getOrNull(1)
        if (best != null && best.score >= 0.99 && !(second != null && second.score >= best.score)) {
            ctx.log("\"$query\" → ${best.item.name} (${best.item.sku}) at ₹${jsNumber(best.item.unitPrice)}", "info")
            return done("unit_price" to numJson(best.item.unitPrice), "sku" to js(best.item.sku), "matched_name" to js(best.item.name))
        }
        if (best != null) {
            val top = matches.filter { it.score >= best.score }.map { it.item.name }
            return ConnectorResult.NeedsInput("product", "Which one did they mean by \"$query\"?", top)
        }
        return ConnectorResult.NeedsInput("product", "I don't have \"$query\" in the catalogue. Which item did they mean?", options)
    }

    private fun stockItem(inputs: JsonObject): CatalogItem {
        val sku = inputs["sku"].str()
        return world.catalog().firstOrNull { it.sku == sku } ?: throw PermanentError("No catalogue item with SKU \"$sku\"")
    }

    /** Short stock asks how many to send (the answer replaces the order quantity); no stock stops the run. */
    private suspend fun checkStock(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val item = stockItem(inputs)
        val want = num(inputs["quantity"], "quantity")
        val left = item.stock
        if (left == null) {
            ctx.log("${item.name}: stock is not tracked, so it was not checked", "info")
            return done("in_stock" to JsonPrimitive(true), "left" to JsonNull)
        }
        if (want <= 0) {
            return ConnectorResult.Halt(mapOf("in_stock" to JsonPrimitive(false), "left" to JsonPrimitive(left)),
                "The order quantity is ${jsNumber(want)}, so nothing was recorded, billed or sent.")
        }
        if (want <= left) {
            ctx.log("${item.name}: $left in stock, ${jsNumber(want)} needed", "info")
            return done("in_stock" to JsonPrimitive(true), "left" to JsonPrimitive(left))
        }
        if (left == 0) {
            return ConnectorResult.Halt(mapOf("in_stock" to JsonPrimitive(false), "left" to JsonPrimitive(0)),
                "${item.name} is out of stock, so nothing was recorded, billed or sent. Add stock on the Sheet tab, then run it again.")
        }
        return ConnectorResult.NeedsInput("quantity",
            "Only $left ${item.name} left, but the order asks for ${jsNumber(want)}. How many should go out?", listOf("$left"))
    }

    private suspend fun deductStock(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val item = stockItem(inputs)
        val qty = Math.round(num(inputs["quantity"], "quantity")).toInt()
        val before = item.stock
        val left = world.adjustStock(item.sku, -qty)
        if (before == null || left == null) {
            ctx.log("${item.name}: stock is not tracked", "info")
            return done("left" to JsonNull)
        }
        ctx.log("${item.name}: stock $before → $left", "info")
        if (before - qty < 0) ctx.log("${item.name}: sold $qty but only $before were left; stock set to 0", "warn")
        else if (left == 0) ctx.log("${item.name} is now out of stock", "warn")
        return done("left" to JsonPrimitive(left))
    }

    private suspend fun multiply(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult =
        done("result" to numJson(round2(num(inputs["a"], "a") * num(inputs["b"], "b"))))

    private suspend fun add(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val values = inputs["values"] as? JsonArray ?: throw PermanentError("\"values\" must be a list of numbers")
        var sum = 0.0
        values.forEachIndexed { i, v -> sum += num(v, "values[$i]") }
        return done("result" to numJson(round2(sum)))
    }

    // ───────────── the world: sheets, invoices, drafts, calendar ─────────────

    private fun sheetNames(wf: Workflow): Set<String> {
        val names = linkedSetOf<String>()
        names.addAll(SampleData.SHEETS.keys)
        for (s in wf.steps) {
            if (s.action == ActionId.SHEET_APPEND_ROW || s.action == ActionId.SHEET_FIND_DUPLICATE) {
                val sheet = s.inputs["sheet"]
                if (sheet is JsonPrimitive && sheet.isString && findRefs(sheet).isEmpty()) names.add(sheet.content)
            }
        }
        return names
    }

    private suspend fun generateId(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val prefix = inputs["prefix"].str()
        if (prefix.isEmpty()) throw PermanentError("\"prefix\" is required")
        val digitsIn = inputs["digits"].asNumber() ?: inputs["digits"].str().toDoubleOrNull() ?: 0.0
        val startIn = inputs["start"].asNumber() ?: inputs["start"].str().toDoubleOrNull() ?: 0.0
        val digits = max(1, min(8, if (digitsIn == 0.0) 4 else digitsIn.toInt()))
        val start = max(1, if (startIn == 0.0) 1 else startIn.toInt())

        // Same workflow + step + trigger → same ID (so a re-run deduplicates downstream side effects).
        val key = sha256(canonicalJson(jsonOf(
            "wf" to js(ctx.workflow.id), "step" to js(ctx.stepId), "trigger" to js(ctx.trigger), "prefix" to js(prefix),
        )))
        return idLock.withLock {
            val reservations = store.ledgerGet(ID_RESERVATIONS_KEY) ?: emptyMap()
            reservations[key]?.let {
                ctx.log("Re-using ${it.str()} already allocated to this input", "info")
                return@withLock done("id" to js(it.str()))
            }
            val taken = world.invoices().map { it.invoiceNo } +
                sheetNames(ctx.workflow).flatMap { n -> world.sheet(n)?.rows?.flatMap { r -> r.values.map { it.str() } } ?: emptyList() } +
                reservations.values.map { it.str() }
            val highest = taken.filter { it.startsWith(prefix) }
                .mapNotNull { it.substring(prefix.length).toLongOrNull() }
                .fold(0L) { a, b -> max(a, b) }
            val id = prefix + max(highest + 1, start.toLong()).toString().padStart(digits, '0')
            store.ledgerPut(ID_RESERVATIONS_KEY, reservations + (key to js(id)))
            done("id" to js(id))
        }
    }

    private suspend fun findDuplicate(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val sheetName = inputs["sheet"].str()
        val column = inputs["column"].str()
        val value = inputs["value"].str().trim().lowercase()
        val sheet = world.sheet(sheetName) ?: throw PermanentError("No sheet named \"$sheetName\"")
        val index = sheet.rows.indexOfFirst { r -> r[column].str().trim().lowercase() == value }
        if (index < 0) {
            ctx.log("\"${inputs["value"].str()}\" is not in $sheetName.$column", "info")
            return done("exists" to JsonPrimitive(false), "row" to JsonPrimitive(0))
        }
        val output = linkedMapOf<String, JsonElement>("exists" to JsonPrimitive(true), "row" to JsonPrimitive(index + 1))
        val onDuplicate = inputs["on_duplicate"].str().ifEmpty { "stop" }
        if (onDuplicate == "continue") return ConnectorResult.Done(output)
        return ConnectorResult.Halt(output, "\"${inputs["value"].str()}\" is already in $sheetName (row ${index + 1}), so nothing was added again.")
    }

    private suspend fun appendRow(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val sheetName = inputs["sheet"].str()
        val row = inputs["row"] as? JsonObject ?: throw PermanentError("\"row\" must be {column: value}")
        val clean = linkedMapOf<String, JsonPrimitive>()
        for ((col, v) in row) clean[col] = v.asNumber()?.let { numJson(it) } ?: JsonPrimitive(v.str())
        val rowNumber = world.appendRow(sheetName, clean)
        ctx.log("Added row $rowNumber to $sheetName", "info")
        return done("row_number" to JsonPrimitive(rowNumber))
    }

    private suspend fun generateInvoice(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val items = (inputs["items"] as? JsonArray) ?: JsonArray(emptyList())
        if (items.isEmpty()) throw PermanentError("\"items\" must list at least one item")
        val invoice = Invoice(
            invoiceNo = inputs["invoice_no"].str(),
            customer = inputs["customer"].str(),
            items = items.mapIndexed { i, it ->
                val o = it as? JsonObject ?: JsonObject(emptyMap())
                InvoiceItem(o["name"].str(), num(o["qty"], "items[$i].qty"), num(o["unit_price"], "items[$i].unit_price"))
            },
            total = num(inputs["total"], "total"),
            shop = inputs["shop"].str(),
            createdAt = clock(),
        )
        val path = effects.renderInvoicePdf(invoice)
        world.saveInvoice(invoice.copy(pdfPath = path))
        ctx.log("Invoice ${invoice.invoiceNo} created for ${invoice.customer} (₹${jsNumber(invoice.total)})", "info")
        return done("pdf_ref" to js("invoice:${invoice.invoiceNo}"), "invoice_no" to js(invoice.invoiceNo), "pdf_path" to js(path))
    }

    /** The PDF of an invoice made earlier in this run, to attach to its message. */
    private fun invoicePdfOf(ctx: ConnectorContext): String? {
        val run = ctx.run()
        return ctx.workflow.steps.filter { it.action == ActionId.INVOICE_GENERATE }
            .firstNotNullOfOrNull { s -> run.steps[s.id]?.output?.get("pdf_path")?.str()?.takeIf { it.isNotEmpty() } }
    }

    private suspend fun prepareMessage(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val channel = if (inputs["channel"].str() == "email") "email" else "whatsapp"
        val to = inputs["to"].str().trim()
        val text = inputs["text"].str()
        // Deterministic draft id: preparing the same message twice gives the same draft.
        val id = "draft-" + sha256(canonicalJson(jsonOf("channel" to js(channel), "to" to js(to), "text" to js(text)))).take(12)
        val link = if (channel == "whatsapp") {
            val digits = to.replace(Regex("\\D"), "").replace(Regex("^(\\d{10})$"), "91$1")
            "https://wa.me/$digits?text=${encodeURIComponent(text)}"
        } else {
            "mailto:${encodeURIComponent(to)}?subject=${encodeURIComponent("Update from " + world.shopName)}&body=${encodeURIComponent(text)}"
        }
        val existing = world.drafts().firstOrNull { it.id == id }
        world.saveDraft(Draft(id, to, channel, text, existing?.sent ?: false, existing?.attachmentPath ?: invoicePdfOf(ctx), ctx.runId))
        ctx.log("Draft $channel message for ${to.ifEmpty { "a contact you pick" }} (not sent)", "info")
        return done("draft_ref" to js(id), "text" to js(text), "link" to js(link))
    }

    private suspend fun sendMessage(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val id = inputs["draft_ref"].str()
        var draft = world.drafts().firstOrNull { it.id == id } ?: throw PermanentError("No draft \"$id\"")
        if (draft.attachmentPath == null) {
            invoicePdfOf(ctx)?.let { pdf -> draft = draft.copy(attachmentPath = pdf); world.saveDraft(draft) }
        }
        if (!effects.deliver(draft)) throw PermanentError("Could not open ${if (draft.channel == "email") "the email app" else "WhatsApp"} to send it")
        world.markDraftSent(id)
        ctx.log("Sent to ${draft.to.ifEmpty { "contact" }} via ${draft.channel}", "info")
        return done("sent" to JsonPrimitive(true))
    }

    private suspend fun createEvent(inputs: JsonObject, ctx: ConnectorContext): ConnectorResult {
        val event = CalendarEvent(
            id = "evt-" + sha256(canonicalJson(inputs)).take(10),
            title = inputs["title"].str(),
            date = inputs["date"].str(),
            attendee = inputs["attendee"].str(),
        )
        world.addCalendarEvent(event)
        ctx.log("Calendar: \"${event.title}\" on ${event.date} with ${event.attendee}", "info")
        return done("event_ref" to js(event.id))
    }

    companion object {
        const val EXTRACT_TIMEOUT_MS = 12_000L
    }
}
