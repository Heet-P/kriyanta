package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * `{{root.path}}` references inside step inputs. Port of app/src/engine/template.ts.
 *   root = "trigger" | "const" | <step id>
 * A string that is exactly one reference keeps the referenced value's type; anything else is string interpolation.
 */

private val REF = Regex("""\{\{\s*([A-Za-z_]\w*(?:\.\w+)*)\s*\}\}""")
private val SINGLE_REF = Regex("""^\{\{\s*([A-Za-z_]\w*(?:\.\w+)*)\s*\}\}$""")

/** Fields available under `{{trigger.*}}`. */
val TRIGGER_FIELDS = listOf("message", "payload", "image_ref", "sender")

data class Ref(val root: String, val path: List<String>, val raw: String)

private fun toRef(raw: String): Ref {
    val parts = raw.split(".")
    return Ref(parts[0], parts.drop(1), raw)
}

/** Every reference inside an input value (recursing into arrays/objects). */
fun findRefs(value: JsonElement?): List<Ref> = when (value) {
    is JsonPrimitive -> if (value.isString) REF.findAll(value.content).map { toRef(it.groupValues[1]) }.toList() else emptyList()
    is JsonArray -> value.flatMap { findRefs(it) }
    is JsonObject -> value.values.flatMap { findRefs(it) }
    else -> emptyList()
}

fun findRefs(inputs: Map<String, JsonElement>): List<Ref> = inputs.values.flatMap { findRefs(it) }

/** If the value is exactly one `{{ref}}`, return it. */
fun singleRef(value: JsonElement?): Ref? {
    if (value !is JsonPrimitive || !value.isString) return null
    val m = SINGLE_REF.find(value.content) ?: return null
    return toRef(m.groupValues[1])
}

/** Read a dotted path ("fields.quantity") out of a nested object. */
fun getPath(obj: JsonElement?, path: List<String>): JsonElement? {
    var cur: JsonElement? = obj
    for (key in path) {
        cur = (cur as? JsonObject)?.get(key) ?: return null
    }
    return cur
}

/** Resolve all references in a value. Unknown references resolve to null / empty string. */
fun resolveValue(value: JsonElement, lookup: (Ref) -> JsonElement?): JsonElement = when (value) {
    is JsonPrimitive -> if (!value.isString) value else {
        val single = singleRef(value)
        if (single != null) lookup(single) ?: JsonNull
        else JsonPrimitive(REF.replace(value.content) { m -> lookup(toRef(m.groupValues[1])).str() })
    }
    is JsonArray -> JsonArray(value.map { resolveValue(it, lookup) })
    is JsonObject -> JsonObject(value.mapValues { resolveValue(it.value, lookup) })
}

/** Apply [fn] to every string inside a value (used to rewrite references). */
fun mapStrings(value: JsonElement, fn: (String) -> String): JsonElement = when (value) {
    is JsonPrimitive -> if (value.isString) JsonPrimitive(fn(value.content)) else value
    is JsonArray -> JsonArray(value.map { mapStrings(it, fn) })
    is JsonObject -> JsonObject(value.mapValues { mapStrings(it.value, fn) })
}
