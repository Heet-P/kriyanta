package com.naanstop.kriyanta.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.floor

/*
 * Small JSON helpers that give the Kotlin engine the same value semantics as the web prototype's JavaScript:
 * whole numbers are integers (3, not 3.0), String(v) / Number(v) conversions, canonical JSON for hashing.
 */

/** The JSON codec used across core (lenient, ignores unknown keys). */
val KriyantaJson: Json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

/** JS `String(n)` for a number: 3.0 → "3", 1497.5 → "1497.5". */
fun jsNumber(d: Double): String =
    if (d.isFinite() && d == floor(d) && abs(d) < 1e15) d.toLong().toString() else d.toString()

/** A number as JSON, integer-valued when whole (so rows read `Qty: 3`, not `3.0`). */
fun numJson(d: Double): JsonPrimitive =
    if (d.isFinite() && d == floor(d) && abs(d) < 1e15) JsonPrimitive(d.toLong()) else JsonPrimitive(d)

internal fun JsonElement?.isJsNull(): Boolean = this == null || this is JsonNull

internal fun JsonPrimitive.isNumber(): Boolean =
    !isString && this !is JsonNull && booleanOrNull == null && content.toDoubleOrNull() != null

internal fun JsonPrimitive.isBool(): Boolean = !isString && this !is JsonNull && booleanOrNull != null

/** The number in a JSON number primitive, else null (strings are not numbers here). */
internal fun JsonElement?.asNumber(): Double? =
    if (this is JsonPrimitive && isNumber()) content.toDouble() else null

/** JS `String(v)` with null/undefined → "" and objects → JSON (the web's `str()` / template stringify). */
fun JsonElement?.str(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> when {
        isString -> content
        isNumber() -> jsNumber(content.toDouble())
        else -> content
    }
    else -> toString()
}

internal fun js(s: String): JsonPrimitive = JsonPrimitive(s)

internal fun jsonOf(vararg pairs: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*pairs))

internal fun jsonArrayOf(items: List<String>): JsonArray = JsonArray(items.map { JsonPrimitive(it) })

/** Normalises numbers (3.0 → 3) recursively so equal values compare and hash equal. */
fun normalize(e: JsonElement): JsonElement = when (e) {
    is JsonPrimitive -> if (e.isNumber()) numJson(e.content.toDouble()) else e
    is JsonArray -> JsonArray(e.map { normalize(it) })
    is JsonObject -> JsonObject(e.mapValues { normalize(it.value) })
}

/** JSON with sorted object keys (same as the web's canonicalJson), so equal values always hash the same. */
fun canonicalJson(e: JsonElement?): String = when (e) {
    null, JsonNull -> "null"
    is JsonPrimitive -> when {
        e.isString -> JsonPrimitive(e.content).toString()
        e.isNumber() -> jsNumber(e.content.toDouble())
        else -> e.content
    }
    is JsonArray -> e.joinToString(",", "[", "]") { canonicalJson(it) }
    is JsonObject -> e.entries.sortedBy { it.key }
        .joinToString(",", "{", "}") { (k, v) -> "${JsonPrimitive(k)}:${canonicalJson(v)}" }
}

fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** Idempotency key of a side-effect step: SHA-256 of workflowId + version + stepId + resolved inputs. */
fun idempotencyKey(workflowId: String, version: Int, stepId: String, inputs: JsonElement): String =
    sha256(canonicalJson(jsonOf(
        "workflowId" to js(workflowId), "version" to JsonPrimitive(version), "stepId" to js(stepId), "inputs" to inputs,
    )))

/** JS `encodeURIComponent`. */
fun encodeURIComponent(s: String): String {
    val keep = "-_.!~*'()"
    val sb = StringBuilder()
    for (b in s.toByteArray(Charsets.UTF_8)) {
        val c = (b.toInt() and 0xff)
        val ch = c.toChar()
        if (c < 0x80 && (ch.isLetterOrDigit() || keep.indexOf(ch) >= 0)) sb.append(ch)
        else sb.append('%').append("%02X".format(c))
    }
    return sb.toString()
}

/** JS `Number(x).toString(36)` for a non-negative long. */
internal fun Long.base36(): String = java.lang.Long.toString(this, 36)
