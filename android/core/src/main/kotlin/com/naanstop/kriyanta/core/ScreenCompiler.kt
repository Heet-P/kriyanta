package com.naanstop.kriyanta.core

/*
 * On-device fallback for teach-by-screen-recording (SCREEN_TEXT traces), used when the `compile_screen` AI task is
 * slow or unreachable. New on Android (no web counterpart).
 *
 * 1. The first WhatsApp frame is the message that started the task. The scenario's fields are extracted from it.
 * 2. A value that appears in that message AND later in another app's frame (a sheet, an invoice) was carried over
 *    by the user → an input variable (higher confidence when it was seen being copied).
 * 3. What the later frames show (a sheet grid, an invoice, a catalogue price, a reply in WhatsApp, an email, a
 *    calendar) becomes a plain-language description of the task, which the voice intent compiler turns into steps.
 *    So both paths share one verified step vocabulary, and the reasoning quotes what was seen.
 */

private fun isWhatsApp(app: String) = app.contains("whatsapp", ignoreCase = true)

internal fun compileScreenLocal(trace: DemoTrace, facts: VoiceFacts, now: Long): Proposal {
    val frames = trace.events.filter { it.type == DemoEventType.SCREEN_TEXT }
    val text = { e: DemoEvent -> listOf(e.context ?: "", e.value ?: "").joinToString("\n") }
    val startIndex = frames.indexOfFirst { isWhatsApp(it.app) }
    val message = if (startIndex >= 0) frames[startIndex].context ?: frames[startIndex].value ?: "" else ""
    val later = if (startIndex >= 0) frames.drop(startIndex + 1) else frames
    val laterOther = later.filter { !isWhatsApp(it.app) }
    val laterText = laterOther.joinToString("\n") { text(it) }
    val all = frames.joinToString("\n") { text(it) }
    fun saw(re: String, inText: String = laterText) = Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(inText)

    val seen = mutableListOf<String>()
    if (startIndex >= 0) seen.add("I watched ${frames.size} screens. It starts in WhatsApp with a message.")
    else seen.add("I watched ${frames.size} screens.")

    // Describe the task in words the intent compiler understands.
    val clauses = mutableListOf<String>()
    val apps = laterOther.map { it.app }.distinct()
    val sheetSeen = apps.any { it.contains("sheets") } || saw("\\bsheet\\b|customer\\s+product|\\bqty\\b|unit price")
    val replied = later.any { isWhatsApp(it.app) && !it.value.isNullOrBlank() }
    when (trace.scenario) {
        ScenarioId.ORDERS -> {
            clauses.add("jab bhi order aaye")
            val prices = facts.catalog.map { jsNumber(it.unitPrice) }
            val invoiceSeen = saw("invoice|\\bbill\\b|INV-\\d")
            if (saw("catalog|catalogue|price|rate") || prices.any { Regex("(?<!\\d)$it(?!\\d)").containsMatchIn(laterText) } || invoiceSeen) clauses.add("price catalogue se lo")
            if (sheetSeen || !invoiceSeen) clauses.add("Orders sheet mein daalo")
            if (invoiceSeen) clauses.add("bill banao")
            if (replied || saw("thank you|confirmed", all)) clauses.add("WhatsApp pe confirm karo")
        }
        ScenarioId.EXPENSES -> {
            clauses.add("receipt ki photo aaye")
            clauses.add("Expenses sheet mein daalo")
            if (saw("category|travel|food|office", all)) clauses.add("category lagao")
            if (saw("@|reimburs|gmail|mail", all)) clauses.add("accounts ko email bhejo")
        }
        ScenarioId.EVENTS -> {
            clauses.add("registration aaye")
            if (sheetSeen || saw("already|duplicate|search")) clauses.add("pehle check karo already registered toh nahi")
            clauses.add("Participants sheet mein daalo")
            if (saw("KRY-|\\bID\\b")) clauses.add("ID do")
            if (replied || saw("@|registered|confirm")) clauses.add("email pe confirm karo")
            if (apps.any { it.contains("calendar") } || saw("calendar|invite")) clauses.add("calendar invite bhejo")
        }
    }
    val narration = trace.narration.trim()
    val description = (listOfNotNull(narration.ifEmpty { null }) + clauses).joinToString(", ")
    val base = compileVoiceLocal(description, trace.scenario, trace.id, facts, now)

    // Values carried from the message into later screens are the inputs; show them as demonstrated values.
    val extract = base.workflow.steps.firstOrNull { it.action == ActionId.AI_EXTRACT }
    val schema = (extract?.inputs?.get("schema") as? kotlinx.serialization.json.JsonObject)?.mapValues { it.value.str() } ?: emptyMap()
    val found = if (message.isNotBlank()) localExtract(message, schema, facts.catalog).fields else emptyMap()
    val carried = mutableListOf<String>()
    val variables = base.workflow.variables.map { v ->
        val value = found[v.name]?.takeIf { !it.isJsNull() }?.str() ?: return@map v
        val later = laterText.isNotEmpty() && (norm(laterText).contains(norm(value)) ||
            (numberOf(value)?.let { n -> Regex("""\d[\d,]*(?:\.\d+)?""").findAll(laterText).any { it.value.replace(",", "").toDoubleOrNull() == n } } ?: false) ||
            (matchProduct(value, facts.catalog)?.let { it == matchProduct(laterText, facts.catalog) } ?: false))
        if (later) carried.add("\"$value\" ({{${v.name}}})")
        v.copy(
            demonstratedValue = value,
            confidence = if (later) 0.9 else 0.75,
            rationale = if (later) "\"$value\" is in the WhatsApp message and you copied it into the next screen, so it changes every time."
            else "\"$value\" is in the WhatsApp message, so it is read fresh each time.",
        )
    }
    if (carried.isNotEmpty()) seen.add("Values from the message that reappeared on later screens: ${carried.joinToString(", ")} → inputs.")
    if (apps.isNotEmpty()) seen.add("Later you used: ${apps.joinToString(", ")}.")
    seen.add("From what I saw, the task is: \"$description\".")

    return base.copy(
        workflow = base.workflow.copy(variables = variables, name = base.workflow.name),
        reasoning = seen + base.reasoning.drop(1), // drop the voice compiler's "You said" line
    )
}
