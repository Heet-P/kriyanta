package com.naanstop.kriyanta.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor

/**
 * The compiler's verifier. Port of app/src/engine/validate.ts. Whatever proposed the workflow (Gemini or the
 * local generalizer), nothing runs unless this returns no errors.
 */
fun validateWorkflow(wf: Workflow): List<ValidationIssue> {
    val issues = mutableListOf<ValidationIssue>()
    fun err(code: String, message: String, stepId: String? = null) {
        issues.add(ValidationIssue("error", stepId, code, message))
    }

    if (wf.steps.isEmpty()) {
        err("MISSING_INPUT", "Workflow has no steps.")
        return issues
    }

    val seen = mutableSetOf<String>()
    for (s in wf.steps) {
        if (s.id in seen) err("DUPLICATE_STEP_ID", "Step id \"${s.id}\" is used more than once.", s.id)
        seen.add(s.id)
    }
    val byId = linkedMapOf<String, Step>()
    for (s in wf.steps) byId[s.id] = s // last wins, like JS new Map(entries)

    for (step in wf.steps) {
        val spec = Registry.ACTIONS[step.action]
        if (spec == null) {
            err("UNKNOWN_ACTION", "\"${step.action}\" is not in the action registry.", step.id)
            continue
        }
        val inputs = step.inputs

        for ((name, def) in spec.inputs) {
            val v = inputs[name]
            if (def.required && (v == null || v is JsonNull || (v is JsonPrimitive && v.isString && v.content == ""))) {
                err("MISSING_INPUT", "${step.action} needs input \"$name\".", step.id)
            }
        }

        for (d in step.dependsOn) if (d !in byId) err("BAD_REFERENCE", "depends_on \"$d\" is not a step.", step.id)

        for (ref in findRefs(inputs)) {
            checkRef(ref.root, ref.path, step, byId, wf)?.let { err("BAD_REFERENCE", "{{${ref.raw}}}: $it", step.id) }
        }

        for ((name, def) in spec.inputs) {
            val v = inputs[name]
            if (v == null || v is JsonNull) continue
            val actual = typeOfInput(v, byId)
            if (actual != null && !compatible(def.type, actual)) {
                err("TYPE_MISMATCH", "\"$name\" should be ${def.type} but is $actual.", step.id)
            }
        }
        if (step.action == ActionId.AI_EXTRACT) checkExtractSchema(step) { c, m -> err(c, m, step.id) }

        if (spec.mustApprove && !step.requiresApproval) {
            err("APPROVAL_REQUIRED", "${spec.label} leaves the phone and must have requires_approval: true.", step.id)
        }
    }

    findCycle(wf)?.let { err("CYCLE", "Cycle: ${it.joinToString(" → ")}.", it[0]) }

    val deps = dependencies(wf)
    val used = deps.values.flatten().toSet()
    for (step in wf.steps) {
        val spec = Registry.ACTIONS[step.action] ?: continue
        if (!spec.sideEffect && step.action != ActionId.MESSAGE_PREPARE && step.id !in used) {
            issues.add(ValidationIssue("warning", step.id, "UNUSED_STEP", "Nothing uses the result of \"${step.title}\"."))
        }
    }
    return issues
}

fun hasErrors(issues: List<ValidationIssue>): Boolean = issues.any { it.severity == "error" }

private fun checkRef(root: String, path: List<String>, step: Step, byId: Map<String, Step>, wf: Workflow): String? {
    if (root == "trigger") {
        return if (path.size == 1 && path[0] in TRIGGER_FIELDS) null else "trigger has fields ${TRIGGER_FIELDS.joinToString(", ")}"
    }
    if (root == "const") {
        return if (path.size == 1 && path[0] in wf.constants) null else "no constant \"${path.joinToString(".")}\""
    }
    if (root == step.id) return "a step cannot read its own output"
    val target = byId[root] ?: return "no step \"$root\""
    if (!Registry.isActionId(target.action)) return null // already reported as UNKNOWN_ACTION
    if (path.isEmpty()) return "reference a field, e.g. {{step.field}}"
    val outs = Registry.outputTypes(target.action, target.inputs)
    return if (path[0] in outs) null else "${target.action} has no output \"${path[0]}\" (has ${outs.keys.joinToString(", ")})"
}

private val EXTRACT_FIELD_TYPES = setOf("string", "integer", "number", "date", "email", "phone", "boolean")

private fun checkExtractSchema(step: Step, err: (String, String) -> Unit) {
    val schema = step.inputs["schema"] as? JsonObject ?: return // reported by the type check
    for ((field, type) in schema) {
        if (type !is JsonPrimitive || !type.isString || type.content !in EXTRACT_FIELD_TYPES) {
            err("TYPE_MISMATCH", "schema field \"$field\" has unsupported type $type.")
        }
    }
}

private val NUMERIC_STRING = Regex("""^-?\d+(\.\d+)?$""")

/** The type of an input as written: literal types, or the declared output type of a single reference. */
private fun typeOfInput(v: JsonElement, byId: Map<String, Step>): String? {
    val ref = singleRef(v)
    if (ref != null) {
        val target = byId[ref.root]
        if (target == null || !Registry.isActionId(target.action) || ref.path.size != 1) return null
        val t = Registry.outputTypes(target.action, target.inputs)[ref.path[0]]
        return if (t != null && ' ' !in t) t else null
    }
    return when (v) {
        is JsonPrimitive -> when {
            v.isString -> if (findRefs(v).isNotEmpty()) "string" else if (NUMERIC_STRING.matches(v.content.trim())) "numeric-string" else "string"
            v.isBool() -> "boolean"
            v.isNumber() -> { val d = v.content.toDouble(); if (d == floor(d)) "integer" else "number" }
            else -> null
        }
        is JsonArray -> "array"
        is JsonObject -> "object"
    }
}

private val NUMERIC = setOf("number", "integer", "numeric-string")
private val STRINGISH = setOf("string", "date", "email", "phone", "numeric-string", "number", "integer", "boolean")

private fun compatible(expected: String, actual: String): Boolean = when (expected) {
    "any" -> true
    "string" -> actual in STRINGISH
    "number" -> actual in NUMERIC
    "integer" -> actual == "integer" || actual == "numeric-string"
    "boolean" -> actual == "boolean"
    "object" -> actual == "object"
    "array", "string[]", "number[]" -> actual == "array" || actual.endsWith("[]")
    else -> true
}
