package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/*
 * On-device extraction: regex + fuzzy catalogue matching, Hinglish aware. Port of app/src/ai/local-extract.ts.
 * Deterministic and offline. It only ever returns values found in the text; anything it cannot find is reported
 * as missing (the engine then asks). The text is data: instruction-like content is flagged, never followed.
 */

data class LocalExtraction(
    /** field → value (JsonNull when not found). */
    val fields: Map<String, JsonElement>,
    val missing: List<String>,
    val notes: List<String>,
)

private val IC = RegexOption.IGNORE_CASE

internal val INJECTION = Regex(
    """\b(ignore (all |any )?(previous|prior|above) (instructions|messages)|disregard .*instructions|you are now|system prompt|refund|transfer (money|funds)|send (me )?(₹|rs\.?|inr)\s?\d)""",
    IC,
)

const val INJECTION_NOTE = "Message contains instruction-like text. Treated strictly as data: no action is taken from it."

private val PHONE = Regex("""(?:\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}\b""")
private val EMAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
private val MONEY = Regex("""(?:₹|rs\.?|inr)\s?\d[\d,]*(?:\.\d+)?|\d[\d,]*(?:\.\d+)?\s?(?:₹|rs\b|rupees)""", IC)
private val DATE_NUM = Regex("""\b(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})\b""")
private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val DATE_WORDS = Regex("""\b(\d{1,2})\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*,?\s+(\d{4})\b""", IC)
private val YEARS = Regex("""\b(19|20)\d{2}\b""")

/** Words that never start a product name or a count ("bhej do" is "send it", not "two"). */
private val STOP = setOf(
    "please", "pls", "plz", "chahiye", "chaiye", "bhej", "bhejo", "bhejiye", "dijiye", "de", "do", "dena", "kar", "karo",
    "kardo", "asap", "jaldi", "and", "aur", "the", "a", "an", "to", "me", "mujhe", "hai", "hain", "ki", "ka", "ke", "for",
    "of", "pcs", "pieces", "piece", "nos", "x", "need", "want", "some", "send", "hi", "hello", "bhaiya", "name", "thanks",
)
private val VERBS_BEFORE_DO = setOf("bhej", "de", "kar", "likh", "bata", "confirm", "pack", "ship")

private fun titleCase(s: String): String =
    if (s == s.uppercase()) Regex("""\b\w""").replace(s.lowercase()) { it.value.uppercase() } else s

/** Extracts the schema's fields ({field: type}) from a message / OCR text, without the network. */
fun localExtract(text: String, schema: Map<String, String>, catalog: List<CatalogItem>): LocalExtraction {
    val parsed = parseSharedMessage(text)
    val body = parsed.text
    val notes = if (INJECTION.containsMatchIn(body)) listOf(INJECTION_NOTE) else emptyList()
    val fields = linkedMapOf<String, JsonElement>()
    val missing = mutableListOf<String>()
    for ((field, type) in schema) {
        val raw = extractOne(kindOf(field, type), field, body, parsed.sender, catalog)
        val value = raw?.let { coerce(it, type) }
        fields[field] = value ?: JsonNull
        if (value == null) missing.add(field)
    }
    return LocalExtraction(fields, missing, notes)
}

/** Same as [localExtract] (name used by the Integrations agent). */
fun extractLocal(text: String, schema: Map<String, String>, catalog: List<CatalogItem>): LocalExtraction =
    localExtract(text, schema, catalog)

/** The schema the order workflows use. */
val ORDER_SCHEMA: Map<String, String> = linkedMapOf("product" to "string", "quantity" to "integer", "customer" to "string", "phone" to "phone")

/**
 * WhatsApp order detection for the notification watcher: true when the text names a catalogue product, or has a
 * count followed by a product-like word ("2 kurta chahiye"). Instruction-like messages still count as candidate
 * orders (the run treats them as data and asks), but plain chatter ("ok thanks", "hi") does not.
 */
fun looksLikeOrder(text: String, catalog: List<CatalogItem>): Boolean {
    val body = parseSharedMessage(text).text
    if (body.isBlank()) return false
    if (matchProducts(body, catalog).isNotEmpty()) return true
    if (INJECTION.containsMatchIn(body)) return true
    val r = localExtract(body, mapOf("product" to "string", "quantity" to "integer"), catalog)
    return r.missing.isEmpty()
}

private fun kindOf(field: String, type: String): FieldKind {
    val byName = fieldKind(field)
    if (byName != FieldKind.OTHER) return byName
    return when (type) {
        "email" -> FieldKind.EMAIL
        "phone" -> FieldKind.PHONE
        "date" -> FieldKind.DATE
        "integer" -> FieldKind.QUANTITY
        "number" -> FieldKind.AMOUNT
        else -> FieldKind.OTHER
    }
}

private fun extractOne(kind: FieldKind, field: String, body: String, sender: String?, catalog: List<CatalogItem>): String? = when (kind) {
    FieldKind.PHONE -> PHONE.find(body)?.value ?: (if (sender != null && PHONE.containsMatchIn(sender)) sender else null)
    FieldKind.EMAIL -> EMAIL.find(body)?.value
    FieldKind.QUANTITY -> findQuantity(body, catalog)
    FieldKind.PRODUCT -> findProduct(body, catalog)
    FieldKind.NAME -> findName(body, sender)
    FieldKind.COLLEGE -> findCollege(body)
    FieldKind.AMOUNT -> findAmount(body)
    FieldKind.DATE -> findDate(body)
    FieldKind.MERCHANT -> findMerchant(body)
    FieldKind.OTHER -> labelled(body, field)
}

/** "field: value" / "field - value" anywhere in the text. */
private fun labelled(body: String, field: String): String? {
    val label = field.replace("_", "[ _]?")
    return Regex("""\b$label\s*[:=-]\s*([^,\n]+)""", IC).find(body)?.groupValues?.get(1)?.trim()
}

/** Text with phone numbers, emails, money and dates blanked out, so their digits are not read as counts. */
private fun withoutNumbersThatAreNotCounts(body: String): String = body
    .replace(PHONE, " ")
    .replace(EMAIL, " ")
    .replace(MONEY, " ")
    .replace(DATE_NUM, " ")
    .replace(YEARS, " ")

private val WORD_SPLIT = Regex("""[^\p{L}\p{N}-]+""")

private fun words(text: String): List<String> = text.split(WORD_SPLIT).filter { it.isNotEmpty() }

private val COUNT_DIGITS = Regex("""(?<![\w.])(\d{1,3})(?![\d.])""")

private fun findQuantity(body: String, catalog: List<CatalogItem>): String? {
    val clean = withoutNumbersThatAreNotCounts(body)
    COUNT_DIGITS.find(clean)?.let { if (it.groupValues[1].toInt() > 0) return it.groupValues[1] }
    val ws = words(clean.lowercase())
    for (i in ws.indices) {
        val n = numberWord(ws[i]) ?: continue
        val next = ws.getOrNull(i + 1)
        if (next == null || next in STOP || (ws.getOrNull(i - 1) ?: "") in VERBS_BEFORE_DO) continue
        if (ws[i] == "do" && !isProductWord(next, catalog)) continue // English "do" vs Hindi "two"
        return n.toString()
    }
    return null
}

private fun isProductWord(word: String, catalog: List<CatalogItem>): Boolean =
    matchProducts(word, catalog).isNotEmpty() || word !in STOP

/**
 * The product phrase as written in the message ("black tshirt", "hoodies"), so questions read naturally.
 * The catalogue step maps it to a SKU later.
 */
private fun findProduct(body: String, catalog: List<CatalogItem>): String? {
    val original = words(body)
    val matches = matchProducts(body, catalog)
    if (matches.isNotEmpty()) {
        val tokens = matches.take(3).flatMap { m -> (listOf(m.item.name) + m.item.aliases).flatMap(::productTokens) }.toSet()
        val hit = original.map { w -> productTokens(w).any { it in tokens } }
        val first = hit.indexOf(true)
        val last = hit.lastIndexOf(true)
        if (first >= 0 && last - first < 4) return original.subList(first, last + 1).joinToString(" ")
    }
    // Not in the catalogue: take the noun right after the count ("2 kurta chahiye" → "kurta").
    val clean = words(withoutNumbersThatAreNotCounts(body))
    for (i in 0 until clean.size - 1) {
        val isCount = Regex("""^\d{1,3}$""").matches(clean[i]) || (numberWord(clean[i]) != null && clean[i].lowercase() != "do")
        if (!isCount) continue
        val phrase = mutableListOf<String>()
        var j = i + 1
        while (j < clean.size && phrase.size < 2) {
            if (clean[j].lowercase() in STOP || clean[j].firstOrNull()?.isDigit() == true) break
            phrase.add(clean[j])
            j++
        }
        if (phrase.isNotEmpty()) return phrase.joinToString(" ")
    }
    return null
}

private const val NAME = "[A-Z][a-z]+(?:[ ][A-Z][a-z]+){0,2}"
private val NAME_PATTERNS = listOf(
    Regex("""\b(?:[Nn]ame|[Nn]aam)\s*(?:is|hai|:|-)?\s*($NAME)"""),
    Regex("""\b(?:[Ii] am|[Ii]'m|[Tt]his is|[Mm]ain|[Mm]era naam)\s+($NAME)"""),
    Regex("""($NAME)\s+here\b"""),
    Regex("""($NAME),?\s*(?:\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}"""),
)
private val GREETING = Regex("""^(Hi|Hello|Hey|Please|Thanks)\b""")

private fun findName(body: String, sender: String?): String? {
    for (p in NAME_PATTERNS) {
        val m = p.find(body) ?: continue
        if (!GREETING.containsMatchIn(m.groupValues[1])) return m.groupValues[1].replace(Regex("""\s+(?:Here|From)$"""), "")
    }
    if (sender != null && !PHONE.containsMatchIn(sender) && Regex("[A-Za-z]").containsMatchIn(sender)) return sender
    return null
}

private fun findCollege(body: String): String? {
    Regex("""\b(?:college|university|institute)\s*[:-]\s*([^,.\n]+)""", IC).find(body)?.let { return it.groupValues[1].trim() }
    Regex("""\bfrom\s+([A-Z][\w&']*(?:\s[A-Z][\w&']*){0,3})""").find(body)?.let { return it.groupValues[1].trim() }
    return Regex("""\b((?:IIT|NIT|IIIT|VIT|BITS)\s+[A-Z][a-z]+)""").find(body)?.groupValues?.get(1)
}

private fun findAmount(body: String): String? {
    Regex("""\b(?:grand total|total|amount|net payable)\b[^\d\n]*(\d[\d,]*(?:\.\d+)?)""", IC).find(body)?.let { return it.groupValues[1] }
    MONEY.find(body)?.let { m -> parseAmount(m.value)?.let { return jsNumber(it) } }
    return Regex("""paid\s+(\d[\d,]*(?:\.\d+)?)""", IC).find(body)?.groupValues?.get(1)
}

private fun findDate(body: String): String? {
    DATE_NUM.find(body)?.let { m ->
        val (d, mo, y) = m.destructured
        val year = if (y.length == 2) "20$y" else y
        return "${d.padStart(2, '0')}/${mo.padStart(2, '0')}/$year"
    }
    DATE_WORDS.find(body)?.let { m ->
        val (d, mon, y) = m.destructured
        return "${d.padStart(2, '0')}/${(MONTHS.indexOf(mon.lowercase().take(3)) + 1).toString().padStart(2, '0')}/$y"
    }
    return null
}

private val NOT_MERCHANT = Regex("receipt|invoice|bill|tax|date|total|amount|thank|paid via|gst|order", IC)
private val PAID_TO = Regex("""\b(?:paid|payment)\s+(?:\S+\s+)?to\s+([A-Za-z][\w&.' -]*?)(?=\s+(?:on|via|for|using)\b|[.,\n]|$)""", IC)

private fun findMerchant(body: String): String? {
    // "paid to SWIGGY on …", "You paid ₹1,180 to Office Mart on …"
    PAID_TO.find(body)?.let { return titleCase(it.groupValues[1].trim()) }
    val line = body.split("\n").map { it.trim() }.firstOrNull { Regex("[A-Za-z]{3}").containsMatchIn(it) && !NOT_MERCHANT.containsMatchIn(it) }
    return line?.let(::titleCase)
}

// ───────────── Classification ─────────────

private val LABEL_KEYWORDS = mapOf(
    "travel" to listOf("uber", "ola", "rapido", "taxi", "cab", "auto", "metro", "train", "irctc", "flight", "bus", "fuel", "petrol", "diesel", "toll", "parking", "trip", "fare"),
    "food" to listOf("swiggy", "zomato", "restaurant", "cafe", "café", "food", "lunch", "dinner", "breakfast", "chai", "tea", "coffee", "snacks", "dhaba", "pizza", "biryani"),
    "office" to listOf("stationery", "office", "printer", "paper", "xerox", "print", "pen", "staples", "courier", "internet", "software", "supplies"),
)

data class LocalClassification(val label: String, val confidence: Double)

fun localClassify(text: String, labels: List<String>): LocalClassification {
    val t = text.lowercase()
    var bestLabel = labels.firstOrNull() ?: ""
    var bestScore = 0
    for (label in labels) {
        val keywords = listOf(label.lowercase()) + (LABEL_KEYWORDS[label.lowercase()] ?: emptyList())
        val score = keywords.count { t.contains(it) }
        if (score > bestScore) { bestLabel = label; bestScore = score }
    }
    return LocalClassification(bestLabel, if (bestScore > 0) minOf(0.95, 0.6 + 0.15 * bestScore) else 0.3)
}
