package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The on-device compiler: a deterministic generalizer over one demonstration. Port of app/src/ai/local-compiler.ts.
 *
 * It does not replay clicks. For every value the user moved around it asks "where could this value have come
 * from?" and picks the simplest explanation:
 *
 *   in the trigger message / photo         → input      (extracted each run)
 *   returned by a catalogue search         → lookup     (catalog.lookup)
 *   an ID like INV-0001                    → generated  (id.generate)
 *   a × b or a + b of known values         → derived    (math.multiply / math.add)
 *   picked from a closed set of options    → derived    (text.classify)
 *   none of the above                      → constant
 *   a composed message                     → template   (values replaced by {{refs}})
 *
 * Where one example cannot settle the question (is ₹499 fixed?) it asks.
 */

data class CompileFacts(val shopName: String, val catalog: List<CatalogItem>)

internal data class Slot(
    val group: String, // sheet | invoice | calendar | other
    val sheet: String? = null,
    val label: String,
    val value: String,
    val options: List<String>? = null,
    val computedFrom: String? = null,
)

internal data class Binding(
    val value: String,
    val ref: String,
    val name: String,
    val match: String, // loose: numbers by value, products by catalogue item; exact
    val typed: Slot? = null,
)

private val ID_LIKE = Regex("""^([A-Z][A-Z0-9]*(?:-[A-Z0-9]+)*-)(\d{2,})$""")
private val EMAIL_RE = Regex("""^[\w.+-]+@[\w-]+(\.[\w-]+)+$""")
private val PHONE_RE = Regex("""^(\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}$""")
private val DATE_RE = Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}$|^\d{4}-\d{2}-\d{2}$""")
private val NUMBER_RE = Regex("""^[₹\s]*(\d[\d,]*(?:\.\d+)?)$""")

internal fun compileLocal(trace: DemoTrace, facts: CompileFacts, now: Long): Proposal = Generalizer(trace, facts, now).compile()

internal fun s(v: String): JsonElement = JsonPrimitive(v)

private class Generalizer(private val trace: DemoTrace, private val facts: CompileFacts, private val now: Long) {
    private val reasoning = mutableListOf<String>()
    private val steps = mutableListOf<Step>()
    private val inputs = mutableListOf<Pair<VariableSpec, String>>() // spec, ref
    private val others = mutableListOf<VariableSpec>()
    private val bindings = mutableListOf<Binding>()
    private val constants = linkedMapOf<String, JsonPrimitive>()
    private val clarifications = mutableListOf<Clarification>()
    private val guards = mutableListOf<String>()
    private var triggerText = ""
    private var textRef = ""

    fun compile(): Proposal {
        val events = trace.events
        val narration = trace.narration.trim()
        if (narration.isNotEmpty()) say("You said: \"$narration\"")

        val trigger = detectTrigger(events)
        val slots = collectSlots(events)
        findInputs(events, slots)
        addExtractAndValidate()
        findLookups(events, slots, narration)
        findGenerated(events, slots)
        findDerived(events, slots)
        findClassifications(slots)
        findConstants(slots)
        buildSheetSteps(slots)
        buildInvoiceStep(events, slots)
        buildMessageSteps(events)
        buildCalendarStep(slots)
        gateSteps(steps, listOf("validate") + guards)

        val workflow = Workflow(
            id = "wf-${trace.scenario.wire()}",
            name = workflowName(),
            version = 1,
            scenario = trace.scenario,
            trigger = trigger,
            constants = LinkedHashMap(constants),
            variables = inputs.map { it.first } + others,
            steps = steps.toList(),
            createdAt = now,
            sourceTraceId = trace.id,
        )
        return Proposal(workflow, clarifications.toList(), reasoning.toList())
    }

    private val isPhoto get() = textRef.contains("photo")

    // ── 1. trigger ──

    private fun detectTrigger(events: List<DemoEvent>): WorkflowTrigger {
        val photo = events.firstOrNull { it.type == DemoEventType.CAPTURE_PHOTO }
        val msg = events.firstOrNull { it.type == DemoEventType.READ_MESSAGE }
        if (photo != null) {
            triggerText = photo.context ?: ""
            addStep("read_photo", ActionId.OCR_READ, "Read receipt (on-device OCR)", mapOf("image_ref" to s("{{trigger.image_ref}}")))
            textRef = "{{read_photo.text}}"
            say("It starts from a photo. I read it with on-device OCR, so the image never leaves the phone.")
            return WorkflowTrigger(TriggerType.PHOTO, "A receipt photo (or a shared payment SMS)")
        }
        if (msg != null) {
            triggerText = listOf(msg.value ?: "", msg.context ?: "").joinToString("\n")
            textRef = "{{trigger.message}}"
            say("It starts from a WhatsApp message${if (!msg.context.isNullOrEmpty()) " (yours came from ${msg.context})" else ""}.")
            return WorkflowTrigger(TriggerType.SHARED_MESSAGE, "A WhatsApp message shared to Kriyanta")
        }
        throw IllegalArgumentException("This demonstration has no message or photo to start from. Open a chat or take a photo first.")
    }

    // ── 2. inputs: values that came from the trigger ──

    private fun findInputs(events: List<DemoEvent>, slots: List<Slot>) {
        val selected = events.filter { it.type == DemoEventType.SELECT_TEXT && !it.value.isNullOrEmpty() }.map { it.value!!.trim() }
        val recipients = events.filter { it.type == DemoEventType.COMPOSE_MESSAGE }.map { recipientOf(it).second }
        val candidates = selected + slots.map { it.value } + recipients + slots.filter { it.group == "calendar" }.map { it.value }

        for (value in candidates) {
            if (value.isEmpty() || ID_LIKE.matches(value) || !inTrigger(value)) continue
            if (inputs.any { sameValue(it.first.demonstratedValue, value) }) continue
            val wasSelected = value in selected
            val slot = slots.firstOrNull { sameValue(it.value, value) }
            val name = uniqueName(if (slot != null) nameFromLabel(slot.label) else nameFromShape(value, facts.catalog))
            val type = typeFor(value, name)
            val exact = norm(triggerText).contains(norm(value))
            val where = if (isPhoto) "receipt" else "message"
            val spec = VariableSpec(
                name = name, kind = VariableKind.INPUT, type = type, demonstratedValue = value,
                source = if (textRef == "{{read_photo.text}}") "receipt text (OCR)" else "incoming message",
                confidence = if (exact) (if (wasSelected) 0.97 else 0.9) else 0.85,
                rationale = "\"$value\" is in the $where${if (wasSelected) " (you tapped it)" else ""}, so it changes every time.",
            )
            inputs.add(spec to "{{extract.$name}}")
            bindings.add(Binding(value, "{{extract.$name}}", name, "loose"))
            say("\"$value\" comes from the $where → input {{$name}} ($type).")
        }
        if (inputs.isEmpty()) {
            throw IllegalArgumentException("I could not find any value from the message or photo in what you did. Tap the words you use (name, quantity…) while teaching.")
        }
    }

    private fun addExtractAndValidate() {
        val schema = linkedMapOf<String, JsonElement>()
        for ((spec, _) in inputs) schema[spec.name] = s(spec.type)
        addStep("extract", ActionId.AI_EXTRACT, if (isPhoto) "Extract receipt details" else "Extract details from message",
            mapOf("text" to s(textRef), "schema" to JsonObject(schema)))

        // Ask for what is missing instead of guessing. Phone is optional: a WhatsApp draft can pick the contact.
        fun priority(n: String) = when (fieldKind(n)) { FieldKind.PRODUCT -> 0; FieldKind.QUANTITY -> 1; else -> 2 }
        val required = inputs.map { it.first.name }.filter { fieldKind(it) != FieldKind.PHONE }.sortedBy { priority(it) }
        val fields = linkedMapOf<String, JsonElement>()
        for (n in required) fields[n] = s("{{extract.$n}}")
        addStep("validate", ActionId.VALIDATE_REQUIRED, "Check nothing is missing", mapOf("fields" to JsonObject(fields)), listOf("extract"))
        say("Before anything is written I check ${required.joinToString(", ")} are present; if not, I ask you instead of guessing.")
    }

    // ── 3. lookups: catalogue search, duplicate check ──

    private fun findLookups(events: List<DemoEvent>, slots: List<Slot>, narration: String) {
        for (e in events.filter { it.type == DemoEventType.LOOKUP && !it.value.isNullOrEmpty() }) {
            val target = e.target ?: ""
            if (target.startsWith("sheet.search:")) {
                val parts = target.removePrefix("sheet.search:").split(".")
                val sheet = parts.getOrNull(0)
                val column = parts.getOrNull(1)
                val input = inputs.firstOrNull { sameValue(it.first.demonstratedValue, e.value!!) }
                if (sheet.isNullOrEmpty() || column.isNullOrEmpty() || input == null) continue
                addStep("check_duplicate", ActionId.SHEET_FIND_DUPLICATE, "Already in $sheet?",
                    mapOf("sheet" to s(sheet), "column" to s(column), "value" to s(input.second), "on_duplicate" to s("stop")))
                guards.add("check_duplicate")
                say("You searched $sheet for the ${input.first.name} first → I stop if it is already there, so nothing is added twice.")
                continue
            }
            // Catalogue search
            if (steps.any { it.id == "lookup_price" }) continue
            val item = parseItem(e.context) ?: matchProduct(e.value!!, facts.catalog)
            val input = inputs.firstOrNull { sameValue(it.first.demonstratedValue, e.value!!) }
                ?: inputs.firstOrNull { fieldKind(it.first.name) == FieldKind.PRODUCT }
            if (item != null && input != null) addCatalogLookup(input, item, slots, narration, "what the catalogue returned when you searched \"${e.value}\"")
        }

        // No search, but a typed price equals the catalogue price of the product in the message: same explanation.
        if (steps.any { it.id == "lookup_price" }) return
        for (input in inputs.toList()) {
            val item = matchProduct(input.first.demonstratedValue, facts.catalog) ?: continue
            if (slots.any { numberOf(it.value) == item.unitPrice && !bound(it.value) }) {
                addCatalogLookup(input, item, slots, narration, "the catalogue price of ${item.name}")
                return
            }
        }
    }

    private fun addCatalogLookup(input: Pair<VariableSpec, String>, item: CatalogItem, slots: List<Slot>, narration: String, evidence: String) {
        val priceSlot = slots.firstOrNull { numberOf(it.value) == item.unitPrice }
        val name = uniqueName(if (priceSlot != null) nameFromLabel(priceSlot.label) else "unit_price")
        val saidCatalogue = Regex("catalog|catalogue|price list|rate list|daam|rate card", RegexOption.IGNORE_CASE).containsMatchIn(narration)
        val searched = evidence.contains("searched")
        val price = jsNumber(item.unitPrice)
        addStep("lookup_price", ActionId.CATALOG_LOOKUP, "Look up price in catalogue", mapOf("product" to s(input.second)))
        bindings.add(Binding(item.name, "{{lookup_price.matched_name}}", input.first.name, "exact"))
        bindings.add(Binding(price, "{{lookup_price.unit_price}}", name, "loose"))
        others.add(VariableSpec(
            name, VariableKind.LOOKUP, "number", "₹$price", "catalog.lookup(${input.first.name})",
            minOf(0.95, (if (searched) 0.8 else 0.7) + (if (saidCatalogue) 0.12 else 0.0)),
            "₹$price is $evidence${if (saidCatalogue) ", and you said to take the price from the catalogue" else ""}.",
        ))
        say("₹$price is $evidence → lookup {{$name}} = catalogue price of {{${input.first.name}}}.")
        if (saidCatalogue) say("Your narration mentions the catalogue, so I look the price up every time.")
        clarifications.add(Clarification(
            id = "clar-$name",
            question = "Is ₹$price always the price, or should I look it up in the catalogue each time?",
            options = listOf("Look it up in the catalogue", "Always ₹$price"),
            field = name,
        ))
    }

    // ── 4. generated IDs ──

    private fun findGenerated(events: List<DemoEvent>, slots: List<Slot>) {
        val docs = events.filter { it.type == DemoEventType.CREATE_DOCUMENT && it.value != null && ID_LIKE.matches(it.value!!.trim()) }
        for (e in docs) {
            val value = e.value!!.trim()
            if (bound(value)) continue
            val m = ID_LIKE.find(value)!!
            val prefix = m.groupValues[1]
            val digits = m.groupValues[2]
            val slot = slots.firstOrNull { it.value == value && it.group == "sheet" }
            val name = uniqueName(if (e.target == "invoice") "invoice_no" else if (slot?.sheet != null) "${singular(slot.sheet)}_id" else "ref_id")
            val id = "gen_$name"
            val start = digits.toLong() + 1
            addStep(id, ActionId.ID_GENERATE, "New ${if (e.target == "invoice") "invoice number" else "ID"} ($prefix…)",
                mapOf("prefix" to s(prefix), "digits" to JsonPrimitive(digits.length), "start" to JsonPrimitive(start)))
            bindings.add(Binding(value, "{{$id.id}}", name, "exact"))
            others.add(VariableSpec(
                name, VariableKind.GENERATED, "string", value, "id.generate(\"$prefix\")", 0.9,
                "$value looks like a running number, so every run gets the next one ($prefix${start.toString().padStart(digits.length, '0')}, …).",
            ))
            say("$value is a document number → generated fresh each run with prefix $prefix.")
        }
    }

    // ── 5. derived: arithmetic between known numbers ──

    private fun findDerived(events: List<DemoEvent>, slots: List<Slot>) {
        for (slot in slots) {
            val target = numberOf(slot.value) ?: continue
            if (bound(slot.value)) continue
            // Operands: known numbers, plus typed numbers not explained yet (they become constants, e.g. a fixed rate).
            val typed = slots.filter { it !== slot && numberOf(it.value) != null && numberOf(it.value) != target && !bound(it.value) }
                .map { Binding(it.value, "", nameFromLabel(it.label), "loose", typed = it) }
            val known = bindings.filter { numberOf(it.value) != null } + typed
            fun ok(a: Binding, b: Binding) = !(a.typed != null && b.typed != null)
            val pair = findPair(known) { a, b -> ok(a, b) && numberOf(a.value)!! * numberOf(b.value)!! == target }
            val sumPair = if (pair != null) null else findPair(known) { a, b -> ok(a, b) && numberOf(a.value)!! + numberOf(b.value)!! == target }
            val found = pair ?: sumPair ?: continue
            val (a, b) = found.toList().map { x ->
                if (x.typed == null) x else {
                    val ref = addConstant(x.value, nameFromLabel(x.typed.label))
                    bindings.first { it.ref == ref }
                }
            }
            val name = uniqueName(nameFromLabel(slot.label))
            val id = "calc_$name"
            val sawCalculation = events.any { it.type == DemoEventType.COMPUTE && numberOf(it.value ?: "") == target }
            if (pair != null) addStep(id, ActionId.MATH_MULTIPLY, "${label(name)} = ${a.name} × ${b.name}", mapOf("a" to s(a.ref), "b" to s(b.ref)))
            else addStep(id, ActionId.MATH_ADD, "${label(name)} = ${a.name} + ${b.name}", mapOf("values" to JsonArray(listOf(s(a.ref), s(b.ref)))))
            val op = if (pair != null) "×" else "+"
            bindings.add(Binding(slot.value, "{{$id.result}}", name, "loose"))
            others.add(VariableSpec(
                name, VariableKind.DERIVED, "number", slot.value, "${a.name} $op ${b.name}",
                if (sawCalculation) 0.97 else 0.93, "${slot.value} = ${a.value} $op ${b.value}, so it is computed, not typed.",
            ))
            say("${slot.value} = ${a.value} $op ${b.value} → derived {{$name}} = ${a.name} $op ${b.name}.")
        }
    }

    // ── 6. a value picked from a fixed list → classification ──

    private fun findClassifications(slots: List<Slot>) {
        for (slot in slots) {
            val options = slot.options
            if (options.isNullOrEmpty() || slot.value !in options || bound(slot.value)) continue
            val name = uniqueName(nameFromLabel(slot.label))
            val id = "classify_$name"
            addStep(id, ActionId.TEXT_CLASSIFY, "Classify ${name.replace('_', ' ')}", mapOf("text" to s(textRef), "labels" to jsonArrayOf(options)))
            bindings.add(Binding(slot.value, "{{$id.label}}", name, "exact"))
            others.add(VariableSpec(
                name, VariableKind.DERIVED, "string", slot.value, "classify(${options.joinToString(" / ")})", 0.75,
                "You picked \"${slot.value}\" from a fixed list (${options.joinToString(", ")}) that is not in the text, so each new one gets classified into that list.",
            ))
            say("\"${slot.value}\" was chosen from ${options.joinToString(" / ")} → I classify every new one into those categories.")
        }
    }

    // ── 7. everything else is a constant ──

    private fun findConstants(slots: List<Slot>) {
        for (slot in slots) {
            if (bound(slot.value)) continue
            addConstant(slot.value, if (slot.value == facts.shopName) "shop_name" else constName(slot))
        }
    }

    private fun addConstant(value: String, preferred: String): String {
        bindings.firstOrNull { it.ref.startsWith("{{const.") && it.value == value }?.let { return it.ref }
        val name = uniqueName(preferred)
        val n = numberOf(value)
        constants[name] = if (n != null) numJson(n) else JsonPrimitive(value)
        val ref = "{{const.$name}}"
        bindings.add(Binding(value, ref, name, "exact"))
        val isShop = value == facts.shopName
        others.add(VariableSpec(
            name, VariableKind.CONSTANT, if (n == null) "string" else "number", value, "fixed value",
            if (isShop) 0.95 else 0.7,
            if (isShop) "This is your shop name, the same on every order." else "\"$value\" is not in the message and not computed, so I keep it fixed. Edit it if it changes.",
        ))
        say("\"$value\" is not in the input and not computed → constant {{const.$name}}.")
        return ref
    }

    // ── 8. outputs: sheet rows, invoice, messages, calendar ──

    private fun buildSheetSteps(slots: List<Slot>) {
        val sheets = slots.filter { it.group == "sheet" && it.sheet != null }.map { it.sheet!! }.distinct()
        for (sheet in sheets) {
            val row = linkedMapOf<String, JsonElement>()
            for (sl in slots.filter { it.sheet == sheet }) row[sl.label] = refFor(sl.value)
            addStep("append_${snake(sheet)}", ActionId.SHEET_APPEND_ROW, "Add row to $sheet sheet", mapOf("sheet" to s(sheet), "row" to JsonObject(row)))
            say("Each run adds a row to $sheet: ${row.keys.joinToString(", ")}.")
        }
    }

    private fun buildInvoiceStep(events: List<DemoEvent>, slots: List<Slot>) {
        val doc = events.firstOrNull { it.type == DemoEventType.CREATE_DOCUMENT && it.target == "invoice" }
        val fields = slots.filter { it.group == "invoice" }
        if (doc == null || fields.isEmpty()) return
        fun pick(re: String) = fields.firstOrNull { Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(it.label) }
        fun ref(sl: Slot?): JsonElement = if (sl != null) refFor(sl.value) else s("")
        val shop = ref(pick("shop|seller|from")).let { if (it.str().isEmpty()) s(addConstant(facts.shopName, "shop_name")) else it }
        val inputs = linkedMapOf(
            "invoice_no" to (doc.value?.let { refFor(it.trim()) } ?: s("")),
            "customer" to ref(pick("customer|name|bill")),
            "items" to JsonArray(listOf(jsonOf("name" to ref(pick("product|item")), "qty" to ref(pick("qty|quantity")), "unit_price" to ref(pick("unit|rate|price"))))),
            "total" to ref(pick("total|amount")),
            "shop" to shop,
        )
        addStep("make_invoice", ActionId.INVOICE_GENERATE, "Generate invoice PDF", inputs)
        say("You made an invoice → a real PDF invoice is generated every run.")
    }

    private fun buildMessageSteps(events: List<DemoEvent>) {
        val composed = events.filter { it.type == DemoEventType.COMPOSE_MESSAGE && !it.value.isNullOrEmpty() }
        composed.forEachIndexed { i, e ->
            val (channel, to) = recipientOf(e)
            val suffix = if (composed.size > 1) "_${i + 1}" else ""
            val toRef = if (to.isNotEmpty()) boundRef(to) ?: addConstant(to, if (channel == "email") "recipient_email" else "recipient_phone") else ""
            val (template, used) = templatize(e.value!!, bindings)
            val name = uniqueName("reply")
            others.add(VariableSpec(
                name, VariableKind.TEMPLATE, "string", e.value!!, "template(${used.joinToString(", ")})", 0.9,
                "Your message mixes fixed words with ${used.joinToString(", ").ifEmpty { "no variables" }}; those parts are filled in fresh every run.",
            ))
            say("Your ${if (channel == "email") "email" else "reply"} becomes a template with ${used.joinToString(", ") { "{{$it}}" }}.")
            val prepare = "prepare_message$suffix"
            addStep(prepare, ActionId.MESSAGE_PREPARE, "Draft ${if (channel == "email") "email" else "WhatsApp"} message",
                mapOf("to" to s(toRef), "text" to s(template), "channel" to s(channel)))
            val writes = steps.filter { it.action == ActionId.SHEET_APPEND_ROW || it.action == ActionId.INVOICE_GENERATE }.map { it.id }
            addStep("send_message$suffix", ActionId.MESSAGE_SEND, if (channel == "email") "Send email" else "Send confirmation",
                mapOf("draft_ref" to s("{{$prepare.draft_ref}}")), writes, true)
            say("Sending leaves the phone → it waits for your approval, and only after the records are written.")
        }
    }

    private fun buildCalendarStep(slots: List<Slot>) {
        val fields = slots.filter { it.group == "calendar" }
        if (fields.isEmpty()) return
        fun pick(re: String) = fields.firstOrNull { Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(it.label) }
        fun ref(sl: Slot?): JsonElement = if (sl != null) refFor(sl.value) else s("")
        addStep("create_event", ActionId.CALENDAR_CREATE_EVENT, "Add to calendar", mapOf(
            "title" to ref(pick("title|name|event")), "date" to ref(pick("date|day|when")), "attendee" to ref(pick("attendee|guest|email|with")),
        ))
        say("You added a calendar event → every run creates one for the new person.")
    }

    // ── helpers ──

    private fun addStep(id: String, action: String, title: String, inputs: Map<String, JsonElement>, dependsOn: List<String> = emptyList(), approval: Boolean = false) {
        steps.add(Step(id, action, title, LinkedHashMap(inputs), dependsOn.toList(), approval))
    }

    /** Reference for a demonstrated value: the binding that explains it, else the literal. */
    private fun refFor(value: String): JsonElement = s(boundRef(value) ?: value)

    private fun boundRef(value: String): String? {
        bindings.firstOrNull { it.match == "exact" && it.value == value }?.let { return it.ref }
        return bindings.firstOrNull { sameValue(it.value, value) }?.ref
    }

    private fun bound(value: String) = boundRef(value) != null

    private fun sameValue(a: String, b: String): Boolean {
        val na = numberOf(a)
        val nb = numberOf(b)
        if (na != null || nb != null) return na == nb
        if (norm(a) == norm(b)) return true
        val pa = matchProduct(a, facts.catalog)
        return pa != null && pa == matchProduct(b, facts.catalog)
    }

    private fun inTrigger(value: String): Boolean {
        val n = numberOf(value)
        if (n != null) return Regex("""\d[\d,]*(?:\.\d+)?""").findAll(triggerText).any { it.value.replace(",", "").toDoubleOrNull() == n }
        if (norm(triggerText).contains(norm(value))) return true
        val p = matchProduct(value, facts.catalog)
        return p != null && p == matchProduct(triggerText, facts.catalog)
    }

    private fun uniqueName(base: String): String {
        val taken = inputs.map { it.first.name }.toSet() + others.map { it.name } + constants.keys
        val b = base.ifEmpty { "value" }
        var name = b
        var i = 2
        while (name in taken) name = "${b}_${i++}"
        return name
    }

    private fun workflowName(): String {
        fun has(a: String) = steps.any { it.action == a }
        return when {
            has(ActionId.OCR_READ) -> "Log expense from receipt"
            has(ActionId.SHEET_FIND_DUPLICATE) -> "Register participant"
            has(ActionId.INVOICE_GENERATE) -> "Process customer order"
            else -> "Process shared message"
        }
    }

    private fun say(line: String) { reasoning.add(line) }
}

// ───────────── pure helpers ─────────────

private fun collectSlots(events: List<DemoEvent>): List<Slot> {
    val byTarget = linkedMapOf<String, Slot>()
    for (e in events) {
        if ((e.type != DemoEventType.FILL_FIELD && e.type != DemoEventType.COMPUTE) || e.target.isNullOrEmpty() || e.value == null) continue
        val value = e.value!!.trim()
        if (value.isEmpty()) continue
        val options = e.context?.takeIf { it.startsWith("options:") }?.substring(8)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
        val computedFrom = if (e.type == DemoEventType.COMPUTE) e.context else null
        val target = e.target!!
        val kind = target.substringBefore(':')
        val rest = if (':' in target) target.substringAfter(':').substringBefore(':') else ""
        val slot = when (kind) {
            "sheet.cell" -> {
                val dot = rest.indexOf('.')
                Slot("sheet", rest.substring(0, maxOf(dot, 0)), rest.substring(dot + 1), value, options, computedFrom)
            }
            "invoice.field" -> Slot("invoice", label = rest, value = value, options = options, computedFrom = computedFrom)
            "calendar.field" -> Slot("calendar", label = rest, value = value, options = options, computedFrom = computedFrom)
            else -> Slot("other", label = rest.ifEmpty { kind }, value = value, options = options, computedFrom = computedFrom)
        }
        byTarget[target] = slot // the last value typed into a field wins (keeping its first position, like a JS Map)
    }
    return byTarget.values.toList()
}

private fun recipientOf(e: DemoEvent): Pair<String, String> {
    val target = e.target ?: ""
    val kind = target.substringBefore(':')
    val to = if (':' in target) target.substringAfter(':').trim() else ""
    return (if (kind == "email" || EMAIL_RE.matches(to)) "email" else "whatsapp") to to
}

private fun parseItem(context: String?): CatalogItem? {
    if (context == null) return null
    return try {
        val o = KriyantaJson.parseToJsonElement(context) as? JsonObject ?: return null
        val name = o["name"].str()
        val price = o["unit_price"].asNumber() ?: return null
        if (name.isEmpty()) return null
        CatalogItem(o["sku"].str(), name, (o["aliases"] as? JsonArray)?.map { it.str() } ?: emptyList(), price)
    } catch (e: Exception) {
        null
    }
}

internal fun numberOf(v: String): Double? = NUMBER_RE.find(v.trim())?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

private val NON_WORD = Regex("""[^\p{L}\p{N}@]+""")
internal fun norm(s: String): String = s.lowercase().replace(NON_WORD, " ").trim()

private fun snake(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

private fun singular(s: String): String = snake(s).replace(Regex("ies$"), "y").replace(Regex("s$"), "")

private val LABEL_SYNONYMS = mapOf("qty" to "quantity", "amt" to "amount", "price" to "unit_price", "rate" to "unit_price", "mobile" to "phone")

private fun nameFromLabel(label: String): String = snake(label).let { LABEL_SYNONYMS[it] ?: it }

private fun constName(slot: Slot): String = nameFromLabel(slot.label).let { if (slot.group == "calendar") "event_$it" else it }

private fun nameFromShape(value: String, catalog: List<CatalogItem>): String = when {
    EMAIL_RE.matches(value) -> "email"
    PHONE_RE.matches(value) -> "phone"
    DATE_RE.matches(value) -> "date"
    Regex("""^\d{1,3}$""").matches(value) -> "quantity"
    numberOf(value) != null -> "amount"
    matchProduct(value, catalog) != null -> "product"
    Regex("""^[A-Z][a-z]+( [A-Z][a-z]+)+$""").matches(value) -> "name"
    else -> "text"
}

private fun typeFor(value: String, name: String): String = when {
    EMAIL_RE.matches(value) -> "email"
    PHONE_RE.matches(value) -> "phone"
    DATE_RE.matches(value) -> "date"
    fieldKind(name) == FieldKind.QUANTITY && Regex("""^\d+$""").matches(value) -> "integer"
    numberOf(value) != null -> "number"
    else -> "string"
}

private fun label(name: String): String = name.replace('_', ' ').replaceFirstChar { it.uppercase() }

private fun <T> findPair(items: List<T>, test: (T, T) -> Boolean): Pair<T, T>? {
    for (i in items.indices) for (j in i + 1 until items.size) if (test(items[i], items[j])) return items[i] to items[j]
    return null
}

/**
 * Make every step after validation depend (directly or transitively) on the validate step and on every guard
 * before it. Latest gate first, so a step after a guard gets one edge (to the guard), not a redundant one to
 * validate as well.
 */
internal fun gateSteps(steps: MutableList<Step>, gates: List<String>) {
    for (idx in steps.indices) {
        val id = steps[idx].id
        if (id == "read_photo" || id == "extract" || id == "validate") continue
        val own = gates.indexOf(id) // a guard is only gated by the gates before it
        val applicable = if (own >= 0) gates.subList(0, own) else gates
        for (gate in applicable.reversed()) {
            if (gate !in ancestors(steps, id)) steps[idx] = steps[idx].copy(dependsOn = steps[idx].dependsOn + gate)
        }
    }
}

private fun ancestors(steps: List<Step>, id: String): Set<String> {
    val wf = Workflow("draft", "", 0, ScenarioId.ORDERS, WorkflowTrigger(TriggerType.MANUAL, ""), steps = steps, createdAt = 0)
    val deps = dependencies(wf)
    val out = mutableSetOf<String>()
    val stack = ArrayDeque(deps[id] ?: emptySet())
    while (stack.isNotEmpty()) {
        val d = stack.removeLast()
        if (!out.add(d)) continue
        stack.addAll(deps[d] ?: emptySet())
    }
    return out
}

private val NUM_IN_TEXT = Regex("""(?<![\p{L}\p{N}.,/-])\d[\d,]*(?:\.\d+)?(?![\p{L}\p{N}/-]|[.,]\d)""")

/**
 * Turn a demonstrated message into a template: every known value inside it is replaced by its reference.
 * Longer text values first (so "INV-0001" or a date is never split by a shorter number), then numbers by value
 * ("₹998" → total).
 */
internal fun templatize(text: String, bindings: List<Binding>): Pair<String, List<String>> {
    // A part is either literal text (ref = null) or a reference.
    data class Part(val text: String, val ref: String? = null)
    var parts = listOf(Part(text))
    val used = mutableListOf<String>()
    fun use(b: Binding) { if (b.name !in used) used.add(b.name) }

    fun splitOn(p: String, re: Regex, replace: (String) -> Part): List<Part> {
        val out = mutableListOf<Part>()
        var last = 0
        for (m in re.findAll(p)) {
            out.add(Part(p.substring(last, m.range.first)))
            out.add(replace(m.value))
            last = m.range.last + 1
        }
        out.add(Part(p.substring(last)))
        return out.filter { it.ref != null || it.text.isNotEmpty() }
    }

    val textual = bindings.filter { numberOf(it.value) == null }.sortedByDescending { it.value.length }
    for (b in textual) {
        val re = Regex("""(?<![\p{L}\p{N}])${Regex.escape(b.value)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
        parts = parts.flatMap { p -> if (p.ref == null) splitOn(p.text, re) { use(b); Part("", b.ref) } else listOf(p) }
    }
    val numeric = bindings.filter { numberOf(it.value) != null }
    parts = parts.flatMap { p ->
        if (p.ref != null) listOf(p) else splitOn(p.text, NUM_IN_TEXT) { m ->
            val b = numeric.firstOrNull { numberOf(it.value) == m.replace(",", "").toDoubleOrNull() }
            if (b == null) Part(m) else { use(b); Part("", b.ref) }
        }
    }
    return parts.joinToString("") { it.ref ?: it.text } to used
}
