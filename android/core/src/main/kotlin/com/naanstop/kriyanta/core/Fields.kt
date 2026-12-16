package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor

/*
 * Small, deterministic helpers about field names and values, shared by the engine (clarification questions,
 * answer parsing) and the local extractor. Port of app/src/engine/fields.ts.
 */

enum class FieldKind { NAME, PHONE, EMAIL, QUANTITY, PRODUCT, AMOUNT, DATE, MERCHANT, COLLEGE, OTHER }

private val KIND_RULES = listOf(
    Regex("phone|mobile|whatsapp|contact_no") to FieldKind.PHONE,
    Regex("e?mail") to FieldKind.EMAIL,
    Regex("qty|quantity|count|pieces|units") to FieldKind.QUANTITY,
    Regex("product|item|sku") to FieldKind.PRODUCT,
    Regex("merchant|vendor|store|payee|shop_name") to FieldKind.MERCHANT,
    Regex("amount|price|cost|total|fare") to FieldKind.AMOUNT,
    Regex("date|day|when") to FieldKind.DATE,
    Regex("college|university|institute|school|org") to FieldKind.COLLEGE,
    Regex("name|customer|participant|attendee|sender") to FieldKind.NAME,
)

fun fieldKind(field: String): FieldKind {
    val f = field.lowercase()
    for ((re, kind) in KIND_RULES) if (re.containsMatchIn(f)) return kind
    return FieldKind.OTHER
}

private val NUMBER_WORDS = mapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
    "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "dozen" to 12, "couple" to 2, "pair" to 2,
    "ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6,
    "chhah" to 6, "cheh" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10,
)

private val LEADING_DIGITS = Regex("""^\D*?(\d{1,4})\b""")

/** Parse a count from an answer or a short phrase: "2", "two", "do", "teen pieces". */
fun parseCount(text: String): Int? {
    val t = text.trim().lowercase()
    LEADING_DIGITS.find(t)?.let { m ->
        val n = m.groupValues[1].toInt()
        return if (n > 0) n else null
    }
    for (word in t.split(Regex("[^a-z]+"))) NUMBER_WORDS[word]?.let { return it }
    return null
}

/** The number words table (lower case), for scanning messages. */
fun numberWord(word: String): Int? = NUMBER_WORDS[word.lowercase()]

private val AMOUNT = Regex("""(\d[\d,]*(?:\.\d+)?)""")

fun parseAmount(text: String): Double? {
    val m = AMOUNT.find(text) ?: return null
    return m.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() }
}

fun firstName(name: JsonElement?): String? {
    if (name !is JsonPrimitive || !name.isString || name.content.isBlank()) return null
    return name.content.trim().split(Regex("\\s+"))[0]
}

fun plural(noun: String): String {
    val n = noun.trim()
    if (n.isEmpty()) return "items"
    return if (n.endsWith("s", ignoreCase = true)) n else "${n}s"
}

private val EMAIL_FULL = Regex("""^[\w.+-]+@[\w-]+(\.[\w-]+)+$""")

/** Coerce an answer / extracted value to a field type. Null when it does not fit (the web's `undefined`). */
fun coerce(value: JsonElement?, type: String): JsonElement? {
    if (value.isJsNull()) return null
    val number = value.asNumber()
    val s = value.str().trim()
    if (s.isEmpty()) return null
    return when (type) {
        "integer" -> {
            val n = number ?: parseCount(s)?.toDouble()
            if (n != null && n == floor(n) && n > 0) JsonPrimitive(n.toLong()) else null
        }
        "number" -> {
            val n = number ?: parseAmount(s)
            if (n != null && n.isFinite()) numJson(n) else null
        }
        "email" -> if (EMAIL_FULL.matches(s)) JsonPrimitive(s) else null
        "phone" -> if (s.replace(Regex("\\D"), "").length >= 10) JsonPrimitive(s) else null
        "boolean" -> when {
            Regex("^(true|yes|haan|ha)$", RegexOption.IGNORE_CASE).matches(s) -> JsonPrimitive(true)
            Regex("^(false|no|nahi)$", RegexOption.IGNORE_CASE).matches(s) -> JsonPrimitive(false)
            else -> null
        }
        else -> JsonPrimitive(s)
    }
}

fun coerce(text: String, type: String): JsonElement? = coerce(JsonPrimitive(text), type)
