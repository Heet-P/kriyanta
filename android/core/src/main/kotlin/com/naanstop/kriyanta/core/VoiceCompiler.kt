package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Teach by voice, on the device: a deterministic intent matcher for Hinglish and English. Port of
 * app/src/ai/voice-compiler.ts. It finds which steps were actually asked for ("price catalogue se lo", "sheet mein
 * daalo", "bill banao", "WhatsApp pe confirm karo") and assembles only those, in dependency order. Every decision is
 * explained by quoting the words that caused it. No step is added that was not mentioned, except what safety needs
 * (extract + validate first; approval before sending).
 */

data class VoiceFacts(
    val shopName: String,
    val catalog: List<CatalogItem>,
    val sheets: Map<String, Sheet>,
    val accountsEmail: String,
)

private val IC = RegexOption.IGNORE_CASE

private val SCENARIO_WORDS = linkedMapOf(
    ScenarioId.ORDERS to Regex("""\border|customer|grahak|catalog|catalogue|price|daam|invoice|bill banao|t-?shirt|hoodie|maal\b""", IC),
    ScenarioId.EXPENSES to Regex("""receipt|kharch|expense|reimburs|spent|petrol|fuel|travel|bill ki photo""", IC),
    ScenarioId.EVENTS to Regex("""registration|register|participant|\bevent|fest\b|attendee|college|calendar""", IC),
)

/** Which of the three task families the sentence is about (orders on a tie). */
fun detectScenario(text: String): ScenarioId {
    var best = ScenarioId.ORDERS
    var bestScore = 0
    for ((scenario, re) in SCENARIO_WORDS) {
        val score = re.findAll(text).count()
        if (score > bestScore) { best = scenario; bestScore = score }
    }
    return best
}

private val INTENT = mapOf(
    "trigger" to Regex("""order|aaye|aaya|aata|aate|message|msg|receipt|photo|registration|register|jab bhi|whenever|every time""", IC),
    "price" to Regex("""catalog|catalogue|price|daam|\bdam\b|rate|keemat|kimat""", IC),
    "sheet" to Regex("""sheet|excel|daalo|dalo|daal do|likho|likh do|\brecord|entry|note karo|save""", IC),
    "invoice" to Regex("""\bbill\b|invoice|challan""", IC),
    "confirm" to Regex("""confirm|whatsapp|reply|message|\bmsg\b|bhejo|bhej do|\bsend|batao|inform|e-?mail|\bmail""", IC),
    "approval" to Regex("""pooch|puch|ask me|check with me|approv|permission|mujhse|before sending""", IC),
    "photo" to Regex("""photo|receipt|scan|camera|\bpic""", IC),
    "category" to Regex("""categor|\btype\b|classify|travel|food|office|\bhead\b""", IC),
    "email" to Regex("""e-?mail|\bmail|reimburs|manager|accounts""", IC),
    "draft" to Regex("""draft""", IC),
    "send" to Regex("""bhejo|bhej do|bhejna|\bsend""", IC),
    "duplicate" to Regex("""duplicate|already|pehle se|dobara|twice|repeat|check""", IC),
    "id" to Regex("""\bid\b|registration (number|no)|reg\.? no|number do|unique""", IC),
    "calendar" to Regex("""calendar|invite|reminder""", IC),
)

/** [said] is what the owner said, for the reasoning; [text] is what gets matched (it may add a restatement). */
internal fun compileVoiceLocal(text: String, scenario: ScenarioId, traceId: String, facts: VoiceFacts, now: Long, said: String = text): Proposal =
    VoiceBuilder(text, scenario, traceId, facts, now, said).build()

private class VoiceBuilder(
    private val text: String,
    private val scenario: ScenarioId,
    private val traceId: String,
    private val facts: VoiceFacts,
    private val now: Long,
    private val said: String,
) {
    private val clauses = text.split(Regex("""[,.;!?\n]+|\s(?:aur|and|then|phir|fir|uske baad|after that)\s""", IC)).map { it.trim() }.filter { it.isNotEmpty() }
    private val steps = mutableListOf<Step>()
    private val variables = mutableListOf<VariableSpec>()
    private val constants = linkedMapOf<String, JsonPrimitive>()
    private val clarifications = mutableListOf<Clarification>()
    private val reasoning = mutableListOf<String>()
    private val guards = mutableListOf<String>()

    fun build(): Proposal {
        say("You said: \"$said\"")
        val trigger = when (scenario) {
            ScenarioId.EXPENSES -> expenses()
            ScenarioId.EVENTS -> events()
            ScenarioId.ORDERS -> orders()
        }
        gateSteps(steps, listOf("validate") + guards)
        val workflow = Workflow(
            id = "wf-${scenario.wire()}",
            name = when (scenario) {
                ScenarioId.ORDERS -> "Process customer order"
                ScenarioId.EXPENSES -> "Log expense from receipt"
                ScenarioId.EVENTS -> "Register participant"
            },
            version = 1,
            scenario = scenario,
            trigger = trigger,
            constants = LinkedHashMap(constants),
            variables = variables.toList(),
            steps = steps.toList(),
            createdAt = now,
            sourceTraceId = traceId,
        )
        return Proposal(workflow, clarifications.toList(), reasoning.toList())
    }

    // ── orders ──

    private fun orders(): WorkflowTrigger {
        readMessage("order", linkedMapOf("product" to "string", "quantity" to "integer", "customer" to "string", "phone" to "phone"), listOf("phone"))

        val invoice = heard("invoice")
        val priceSaid = heard("price")
        val priced = priceSaid != null || invoice != null
        if (priced) {
            step("lookup_price", ActionId.CATALOG_LOOKUP, "Look up price in catalogue", mapOf("product" to s("{{extract.product}}")))
            step("calc_total", ActionId.MATH_MULTIPLY, "Total = quantity × unit_price", mapOf("a" to s("{{extract.quantity}}"), "b" to s("{{lookup_price.unit_price}}")))
            variable("unit_price", VariableKind.LOOKUP, "number", "catalog.lookup(product)", if (priceSaid != null) 0.9 else 0.7,
                if (priceSaid != null) "\"$priceSaid\" → the price is looked up in the catalogue every time."
                else "An invoice needs a price, and you did not give one, so I take it from the catalogue.")
            variable("total", VariableKind.DERIVED, "number", "quantity × unit_price", 0.95, "Total is quantity × unit price, computed each time.")
            say(if (priceSaid != null) "\"$priceSaid\" → catalogue lookup for the price, then total = quantity × price."
                else "A bill needs a price → I look it up in the catalogue and compute the total.")
        }
        val product = if (priced) "{{lookup_price.matched_name}}" else "{{extract.product}}"

        heard("sheet")?.let { sheetSaid ->
            val values = linkedMapOf(
                "customer" to "{{extract.customer}}", "product" to product, "qty" to "{{extract.quantity}}", "quantity" to "{{extract.quantity}}",
            )
            if (priced) values += linkedMapOf("unit_price" to "{{lookup_price.unit_price}}", "price" to "{{lookup_price.unit_price}}", "total" to "{{calc_total.result}}")
            appendRow("Orders", sheetSaid, values)
        }

        if (invoice != null) {
            step("gen_invoice_no", ActionId.ID_GENERATE, "New invoice number (INV-…)", mapOf("prefix" to s("INV-"), "digits" to JsonPrimitive(4), "start" to JsonPrimitive(1)))
            shopConstant()
            step("make_invoice", ActionId.INVOICE_GENERATE, "Generate invoice PDF", linkedMapOf(
                "invoice_no" to s("{{gen_invoice_no.id}}"), "customer" to s("{{extract.customer}}"),
                "items" to JsonArray(listOf(jsonOf("name" to s(product), "qty" to s("{{extract.quantity}}"), "unit_price" to s("{{lookup_price.unit_price}}")))),
                "total" to s("{{calc_total.result}}"), "shop" to s("{{const.shop_name}}"),
            ))
            variable("invoice_no", VariableKind.GENERATED, "string", "id.generate(\"INV-\")", 0.9, "\"$invoice\" → every order gets the next invoice number (INV-0001, INV-0002, …).")
            say("\"$invoice\" → a numbered PDF invoice for every order.")
        }

        heard("confirm")?.let { confirm ->
            shopConstant()
            val msg = "Thank you {{extract.customer}}! Your order of {{extract.quantity}} x $product is confirmed." +
                (if (priced) " Total: ₹{{calc_total.result}}." else "") +
                (if (invoice != null) " Invoice {{gen_invoice_no.id}}." else "") +
                " - {{const.shop_name}}"
            message(confirm, "whatsapp", "{{extract.phone}}", msg)
        }
        return WorkflowTrigger(TriggerType.SHARED_MESSAGE, "A WhatsApp order shared to Kriyanta")
    }

    // ── expenses ──

    private fun expenses(): WorkflowTrigger {
        val photo = heard("photo")
        step("read_photo", ActionId.OCR_READ, "Read receipt (on-device OCR)", mapOf("image_ref" to s("{{trigger.image_ref}}")))
        say(if (photo != null) "\"$photo\" → I read the receipt with on-device OCR; the photo never leaves the phone." else "It starts from a receipt photo or payment SMS, read on the device.")
        extract("{{read_photo.text}}", "Extract receipt details", linkedMapOf("merchant" to "string", "amount" to "number", "date" to "date"), emptyList())

        val cats = SampleData.EXPENSE_CATEGORIES
        val category = heard("category")
        if (category != null) {
            step("classify_category", ActionId.TEXT_CLASSIFY, "Classify category", mapOf("text" to s("{{read_photo.text}}"), "labels" to jsonArrayOf(cats)))
            variable("category", VariableKind.DERIVED, "string", "classify(${cats.joinToString(" / ")})", 0.8, "\"$category\" → each receipt is classified as ${cats.joinToString(", ")}.")
            say("\"$category\" → classify each receipt as ${cats.joinToString(" / ")}.")
        }

        heard("sheet")?.let { sheetSaid ->
            val values = linkedMapOf("date" to "{{extract.date}}", "merchant" to "{{extract.merchant}}", "amount" to "{{extract.amount}}")
            if (category != null) values["category"] = "{{classify_category.label}}"
            appendRow("Expenses", sheetSaid, values)
        }

        heard("email")?.let { email ->
            constants["recipient_email"] = JsonPrimitive(facts.accountsEmail)
            variable("recipient_email", VariableKind.CONSTANT, "email", "fixed value", 0.6,
                "\"$email\": I used ${facts.accountsEmail}. Tell me if it should go somewhere else.", facts.accountsEmail)
            clarifications.add(Clarification(
                id = "clar-recipient_email",
                question = "Which email address should get the reimbursement ${if (heard("draft") != null && heard("send") == null) "draft" else "email"}?",
                options = listOf(facts.accountsEmail),
                field = "recipient_email",
            ))
            val msg = "Hi, please reimburse ₹{{extract.amount}} paid to {{extract.merchant}} on {{extract.date}}" +
                (if (category != null) " ({{classify_category.label}})" else "") + ". Receipt attached."
            message(email, "email", "{{const.recipient_email}}", msg)
        }
        return WorkflowTrigger(TriggerType.PHOTO, "A receipt photo (or a shared payment SMS)")
    }

    // ── events ──

    private fun events(): WorkflowTrigger {
        readMessage("registration", linkedMapOf("name" to "string", "email" to "email", "college" to "string"), emptyList())

        heard("duplicate")?.let { dup ->
            step("check_duplicate", ActionId.SHEET_FIND_DUPLICATE, "Already in Participants?",
                mapOf("sheet" to s("Participants"), "column" to s("Email"), "value" to s("{{extract.email}}"), "on_duplicate" to s("stop")))
            guards.add("check_duplicate")
            say("\"$dup\" → if the email is already in Participants, I stop before adding anything.")
        }

        val id = heard("id")
        if (id != null) {
            step("gen_participant_id", ActionId.ID_GENERATE, "New ID (KRY-EVT-…)", mapOf("prefix" to s("KRY-EVT-"), "digits" to JsonPrimitive(3), "start" to JsonPrimitive(1)))
            variable("participant_id", VariableKind.GENERATED, "string", "id.generate(\"KRY-EVT-\")", 0.85, "\"$id\" → each participant gets the next ID (KRY-EVT-001, …).")
            say("\"$id\" → a running participant ID.")
        }

        heard("sheet")?.let { sheetSaid ->
            val values = linkedMapOf<String, String>()
            if (id != null) values["id"] = "{{gen_participant_id.id}}"
            values += linkedMapOf("name" to "{{extract.name}}", "email" to "{{extract.email}}", "college" to "{{extract.college}}")
            appendRow("Participants", sheetSaid, values)
        }

        heard("confirm")?.let { confirm ->
            val msg = "Hi {{extract.name}}, you are registered for TechFest 2026!${if (id != null) " Your ID is {{gen_participant_id.id}}." else ""} Orientation: 20 Dec 2026, ${SampleData.EVENT_TIME}."
            message(confirm, "email", "{{extract.email}}", msg)
        }

        heard("calendar")?.let { calendar ->
            constants["event_title"] = JsonPrimitive(SampleData.EVENT_TITLE)
            constants["event_date"] = JsonPrimitive(SampleData.EVENT_DATE)
            variable("event_title", VariableKind.CONSTANT, "string", "fixed value", 0.7, "The event you run: ${SampleData.EVENT_TITLE}.", SampleData.EVENT_TITLE)
            step("create_event", ActionId.CALENDAR_CREATE_EVENT, "Add to calendar",
                mapOf("title" to s("{{const.event_title}}"), "date" to s("{{const.event_date}}"), "attendee" to s("{{extract.email}}")))
            say("\"$calendar\" → a calendar invite for every participant.")
        }
        return WorkflowTrigger(TriggerType.SHARED_MESSAGE, "A registration message shared to Kriyanta")
    }

    // ── shared pieces ──

    private fun readMessage(what: String, schema: Map<String, String>, optional: List<String>) {
        val said = heard("trigger")
        say(if (said != null) "\"$said\" → it starts when a $what message is shared to Kriyanta." else "It starts when a $what message is shared to Kriyanta.")
        extract("{{trigger.message}}", "Extract details from message", schema, optional)
    }

    private fun extract(text: String, title: String, schema: Map<String, String>, optional: List<String>) {
        step("extract", ActionId.AI_EXTRACT, title, mapOf("text" to s(text), "schema" to JsonObject(schema.mapValues { s(it.value) })))
        val fields = linkedMapOf<String, JsonElement>()
        for ((name, type) in schema) {
            variable(name, VariableKind.INPUT, type, "incoming message", 0.85,
                "Every ${if (scenario == ScenarioId.EXPENSES) "receipt" else "message"} has its own ${name.replace('_', ' ')}, so it is read fresh each time.")
            if (name !in optional) fields[name] = s("{{extract.$name}}")
        }
        step("validate", ActionId.VALIDATE_REQUIRED, "Check nothing is missing", mapOf("fields" to JsonObject(fields)), listOf("extract"))
        say("I read ${schema.keys.joinToString(", ")}; if ${fields.keys.joinToString(", ")} is missing I ask you instead of guessing.")
    }

    /** Row for a sheet: the sheet's real columns, each filled from the value whose name matches it. */
    private fun appendRow(defaultSheet: String, said: String, values: Map<String, String>) {
        val named = facts.sheets.keys.firstOrNull { Regex("""\b${Regex.escape(it)}\b""", IC).containsMatchIn(text) }
        val sheet = named ?: defaultSheet
        val columns = facts.sheets[sheet]?.columns ?: values.keys.toList()
        val row = linkedMapOf<String, JsonElement>()
        for (col in columns) {
            val key = col.lowercase().replace(Regex("[^a-z]+"), "_").trim('_')
            values[key]?.takeIf { it.isNotEmpty() }?.let { row[col] = s(it) }
        }
        step("append_${sheet.lowercase()}", ActionId.SHEET_APPEND_ROW, "Add row to $sheet sheet", mapOf("sheet" to s(sheet), "row" to JsonObject(row)))
        say("\"$said\" → each run adds a row to $sheet: ${row.keys.joinToString(", ")}.")
        if (named == null) {
            clarifications.add(Clarification(
                id = "clar-sheet",
                question = "You said \"$said\". Which sheet should I add each one to?",
                options = listOf(sheet) + facts.sheets.keys.filter { it != sheet },
                field = "sheet",
            ))
        }
    }

    private fun message(said: String, channel: String, to: String, msg: String) {
        step("prepare_message", ActionId.MESSAGE_PREPARE, "Draft ${if (channel == "email") "email" else "WhatsApp"} message",
            mapOf("to" to s(to), "text" to s(msg), "channel" to s(channel)))
        variable("reply", VariableKind.TEMPLATE, "string", "template", 0.8, "\"$said\" → a message built from this run's values.", msg)
        val draftOnly = heard("draft") != null && heard("send") == null
        if (draftOnly) {
            say("\"$said\" → I only draft it; nothing is sent.")
            return
        }
        val writes = steps.filter { it.action == ActionId.SHEET_APPEND_ROW || it.action == ActionId.INVOICE_GENERATE }.map { it.id }
        step("send_message", ActionId.MESSAGE_SEND, if (channel == "email") "Send email" else "Send confirmation",
            mapOf("draft_ref" to s("{{prepare_message.draft_ref}}")), writes, true)
        val ask = heard("approval")
        say(if (ask != null) "\"$ask\" → I wait for your approval before sending (I always do for anything that leaves the phone)."
            else "\"$said\" → sending leaves the phone, so I always ask for your approval first.")
    }

    private fun shopConstant() {
        if ("shop_name" in constants) return
        constants["shop_name"] = JsonPrimitive(facts.shopName)
        variable("shop_name", VariableKind.CONSTANT, "string", "fixed value", 0.95, "Your shop name, the same every time.", facts.shopName)
    }

    private fun step(id: String, action: String, title: String, inputs: Map<String, JsonElement>, dependsOn: List<String> = emptyList(), approval: Boolean = false) {
        steps.add(Step(id, action, title, LinkedHashMap(inputs), dependsOn.toList(), approval))
    }

    private fun variable(name: String, kind: VariableKind, type: String, source: String, confidence: Double, rationale: String, demonstratedValue: String = "") {
        variables.add(VariableSpec(name, kind, type, demonstratedValue, source, confidence, rationale))
    }

    /** The spoken clause that expressed an intent, quoted back in the reasoning. */
    private fun heard(intent: String): String? = clauses.firstOrNull { INTENT.getValue(intent).containsMatchIn(it) }

    private fun say(line: String) { reasoning.add(line) }
}
