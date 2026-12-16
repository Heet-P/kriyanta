package com.naanstop.kriyanta.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.max
import kotlin.math.min

/*
 * Teach → Workflow. Port of app/src/ai/compile.ts.
 *
 *   The AI proposes       (Gemini with the action registry, or the on-device generalizer)
 *   the compiler verifies (validateWorkflow: allowlist, references, types, cycles, approvals)
 *   the engine executes   (startRun, deterministic)
 *
 * A Gemini proposal that fails verification gets exactly one repair round-trip with the issues; if it still fails
 * (or Gemini is slow or unreachable), the on-device compiler is used and the reason is shown in the reasoning.
 */

/** Gemini gets this long (including a repair) before the on-device compiler takes over. */
const val GEMINI_BUDGET_MS = 25_000L
/** A repair round-trip is only attempted when at least this much of the budget is left. */
const val REPAIR_MIN_MS = 6_000L
/** The model on the phone gets this long to restate a spoken instruction (the first call may load the model). */
const val DEVICE_RESTATE_MS = 20_000L

internal data class Proposal(
    val workflow: Workflow,
    val clarifications: List<Clarification>,
    val reasoning: List<String>,
    val model: String? = null,
)

internal class CompileFailed(message: String) : Exception(message)

internal class Compiler(
    private val world: WorldPort,
    private val ai: AiPort?,
    private val clock: () -> Long,
    private val latestVersion: (String) -> Int,
    private val deviceAi: AiPort? = null,
) {
    private fun facts() = CompileFacts(world.shopName, world.catalog())

    suspend fun fromTrace(trace: DemoTrace, offline: Boolean): CompileResult {
        if (trace.events.any { it.type == DemoEventType.SCREEN_TEXT }) {
            val input = jsonOf(
                "frames" to JsonArray(trace.events.filter { it.type == DemoEventType.SCREEN_TEXT }.map { e ->
                    jsonOf(
                        "t" to JsonPrimitive(e.at - trace.startedAt), "app" to js(e.app),
                        "text" to js(e.context ?: ""), "newText" to js(e.value ?: ""),
                    )
                }),
                "narration" to js(trace.narration),
                "scenario" to js(trace.scenario.wire()),
                "actions" to actionBriefs(),
                "context" to worldContext(),
            )
            return compileWith(trace, "screen", offline, { propose("compile_screen", input, trace) }) {
                compileScreenLocal(trace, voiceFacts(), clock())
            }
        }
        val input = jsonOf(
            "trace" to jsonOf(
                "scenario" to js(trace.scenario.wire()),
                "narration" to js(trace.narration),
                "events" to JsonArray(trace.events.map { e ->
                    val m = linkedMapOf<String, JsonElement>("app" to js(e.app), "type" to js(e.type.wire()))
                    e.target?.let { m["target"] = js(it) }
                    e.value?.let { m["value"] = js(it) }
                    e.context?.let { m["context"] = js(it) }
                    JsonObject(m)
                }),
            ),
            "actions" to actionBriefs(),
            "context" to worldContext(),
        )
        return compileWith(trace, "demonstration", offline, { propose("compile", input, trace) }) {
            compileLocal(trace, facts(), clock())
        }
    }

    suspend fun fromNarration(text: String, scenarioIn: ScenarioId?, offline: Boolean): CompileResult {
        val narration = text.trim()
        require(narration.isNotEmpty()) { "Say what should happen, e.g. \"Jab bhi order aaye, sheet mein daalo aur confirm karo\"." }
        val scenario = scenarioIn ?: detectScenario(narration)
        val now = clock()
        val trace = DemoTrace(
            id = "trace-voice-${scenario.wire()}-${now.base36()}",
            scenario = scenario,
            startedAt = now,
            narration = narration,
            events = listOf(DemoEvent(1, now, "chats", DemoEventType.VOICE_NOTE, "teach.voice", narration)),
        )
        val input = jsonOf(
            "narration" to js(narration), "scenario" to js(scenario.wire()),
            "actions" to actionBriefs(), "context" to worldContext(),
        )
        return compileWith(trace, "voice", offline, { propose("compile_narration", input, trace) }) {
            val restated = deviceRestate(narration, scenario)
            if (restated == null) {
                compileVoiceLocal(narration, scenario, trace.id, voiceFacts(), now)
            } else {
                val (instruction, model) = restated
                val p = compileVoiceLocal("$narration\n$instruction", scenario, trace.id, voiceFacts(), now, said = narration)
                p.copy(model = model, reasoning = listOf("$model, running on this phone, read that as: \"$instruction\"") + p.reasoning)
            }
        }
    }

    /**
     * The model on the phone restates free-form speech as one plain instruction that the rule compiler can match.
     * It only rewords: the compiler still decides every step, and the owner reviews the result. Null when there is no
     * model on the phone or it fails, so the rule compiler works from the words alone.
     */
    private suspend fun deviceRestate(narration: String, scenario: ScenarioId): Pair<String, String>? {
        val port = deviceAi ?: return null
        return try {
            val r = withTimeout(DEVICE_RESTATE_MS) {
                port.call("restate", jsonOf("narration" to js(narration), "scenario" to js(scenario.wire())), DEVICE_RESTATE_MS)
            }
            val instruction = (r.result as? JsonObject)?.get("instruction").text()?.trim().orEmpty()
            if (instruction.isEmpty()) null else instruction to r.model
        } catch (e: TimeoutCancellationException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun voiceFacts() = VoiceFacts(world.shopName, world.catalog(), sheets(), SampleData.ACCOUNTS_EMAIL)

    private fun sheets(): Map<String, Sheet> =
        SampleData.SHEETS.mapValues { (name, sample) -> world.sheet(name) ?: sample }

    private suspend fun compileWith(
        trace: DemoTrace,
        taughtBy: String,
        offline: Boolean,
        gemini: suspend () -> Proposal,
        local: suspend () -> Proposal,
    ): CompileResult {
        val version = latestVersion("wf-${trace.scenario.wire()}") + 1
        val notes = mutableListOf<String>()
        val port = ai
        if (!offline && port != null) {
            try {
                val gem = gemini()
                return finish(gem.copy(workflow = gem.workflow.copy(version = version)), "gemini", taughtBy)
            } catch (e: TimeoutCancellationException) {
                notes.add(fallbackNote(e))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notes.add(fallbackNote(e))
            }
        }
        val r = local()
        // A local proposal carries a model name only when the model on the phone helped (see deviceRestate).
        val source = if (r.model != null) "device" else "local"
        return finish(r.copy(reasoning = notes + r.reasoning, workflow = r.workflow.copy(version = version)), source, taughtBy)
    }

    private fun finish(proposed: Proposal, source: String, taughtBy: String): CompileResult {
        val guarded = withStockGuards(proposed.workflow)
        val r = if (guarded == proposed.workflow) proposed else proposed.copy(
            workflow = guarded,
            reasoning = proposed.reasoning + "Added a stock check before anything is recorded, billed or sent, and took the sold " +
                "items off the stock once the confirmation goes out.",
        )
        val issues = validateWorkflow(r.workflow)
        if (hasErrors(issues)) {
            throw IllegalStateException("Compiled workflow failed verification: ${issues.joinToString("; ") { "${it.code} ${it.message}" }}")
        }
        val levels = topoLevels(r.workflow).size
        val approvals = r.workflow.steps.count { it.requiresApproval }
        val reasoning = r.reasoning + ("Verified: ${r.workflow.steps.size} steps in $levels levels, every action allowlisted, " +
            "every {{reference}} resolves, no cycles, $approvals approval checkpoint${if (approvals == 1) "" else "s"}.")
        return CompileResult(r.workflow, r.clarifications, source, reasoning, issues, if (source != "local") r.model else null, taughtBy)
    }

    /**
     * Ask Gemini, verify, and allow one repair round-trip, all inside GEMINI_BUDGET_MS.
     * Throws (→ local fallback, with the reason shown) on timeout, error, or a draft that stays invalid.
     */
    private suspend fun propose(task: String, input: JsonObject, trace: DemoTrace): Proposal {
        val port = ai ?: throw AiUnavailable("No AI port")
        val started = clock()
        val first = withTimeout(GEMINI_BUDGET_MS) { port.call(task, input, GEMINI_BUDGET_MS) }
        var proposal = fromGemini(first.result, trace, clock())
        var issues = validateWorkflow(proposal.workflow).filter { it.severity == "error" }
        val reasoning = proposal.reasoning.toMutableList()

        if (issues.isNotEmpty()) {
            val left = GEMINI_BUDGET_MS - (clock() - started)
            if (left < REPAIR_MIN_MS) throw CompileFailed("its draft had ${issues.size} error(s) and no time was left for a repair")
            reasoning.add("The compiler rejected Gemini's first draft (${issues.joinToString(", ") { it.code }}); I sent the problems back for one repair.")
            val repairInput = JsonObject(input + ("repair" to jsonOf(
                "previous" to first.result,
                "issues" to jsonArrayOf(issues.map { "${if (it.stepId != null) "[${it.stepId}] " else ""}${it.code}: ${it.message}" }),
            )))
            val second = withTimeout(left) { port.call(task, repairInput, left) }
            proposal = fromGemini(second.result, trace, clock())
            issues = validateWorkflow(proposal.workflow).filter { it.severity == "error" }
            if (issues.isNotEmpty()) throw CompileFailed("its repaired draft still had ${issues.size} error(s)")
            reasoning.addAll(proposal.reasoning.filter { it !in reasoning })
            reasoning.add("The repaired draft passed verification.")
        }
        return proposal.copy(reasoning = reasoning, model = first.model)
    }

    private fun actionBriefs(): JsonArray = JsonArray(Registry.ACTIONS.values.map { a ->
        jsonOf(
            "id" to js(a.id),
            "description" to js(a.description),
            "inputs" to JsonObject(a.inputs.mapValues { (_, d) -> jsonOf("type" to js(d.type), "required" to JsonPrimitive(d.required)) }),
            "outputs" to JsonObject(a.outputs.mapValues { js(it.value) }),
            "sideEffect" to JsonPrimitive(a.sideEffect),
            "mustApprove" to JsonPrimitive(a.mustApprove),
        )
    })

    private fun worldContext(): JsonObject = jsonOf(
        "shopName" to js(world.shopName),
        "catalog" to jsonArrayOf(world.catalog().map { "${it.name} (₹${jsNumber(it.unitPrice)})" }),
        "sheets" to JsonObject(sheets().values.associate { it.name to jsonArrayOf(it.columns) }),
        "accountsEmail" to js(SampleData.ACCOUNTS_EMAIL),
        "messageFormat" to js("[15/12/26, 10:41 am] Sender Name: message text (WhatsApp copy format; the sender header names the customer)"),
    )
}

internal fun ScenarioId.wire(): String = name.lowercase()
internal fun DemoEventType.wire(): String = name.lowercase()

/** The plain-language fallback note shown at the top of the reasoning. */
internal fun fallbackNote(e: Throwable): String =
    "Gemini ${friendlyReason(e)}, so the on-device compiler built this workflow instead (same checks, no network needed)."

/** A short, human reason for the fallback note: raw API errors stay in logs, not on screen. */
internal fun friendlyReason(e: Throwable): String {
    val msg = e.message ?: e.toString()
    fun has(re: String) = Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(msg)
    return when {
        e is TimeoutCancellationException || has("timed out|timeout|DEADLINE|504|aborted") -> "took too long to answer"
        has("GEMINI_API_KEY|NO_KEY") -> "is not set up on this server"
        has("429|quota|RESOURCE_EXHAUSTED") -> "is over its usage limit right now"
        has("draft") -> "proposed a workflow that failed verification (${msg.replace(Regex("^its "), "")})"
        has("fetch|network|Failed to|connect|resolve host|unreachable") -> "could not be reached"
        else -> "was unavailable"
    }
}

private val KINDS = mapOf(
    "input" to VariableKind.INPUT, "constant" to VariableKind.CONSTANT, "lookup" to VariableKind.LOOKUP,
    "derived" to VariableKind.DERIVED, "generated" to VariableKind.GENERATED, "template" to VariableKind.TEMPLATE,
)
private val TYPES = setOf("string", "integer", "number", "date", "email", "phone")

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()
private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

/** Convert Gemini's CompileOutput JSON into a Workflow. No judgement here: the validator decides. */
internal fun fromGemini(result: JsonElement, trace: DemoTrace, now: Long): Proposal {
    val out = result.obj() ?: JsonObject(emptyMap())
    val steps = out["steps"].arr().mapNotNull { it.obj() }.map { s ->
        val inputs: Map<String, JsonElement> = try {
            (KriyantaJson.parseToJsonElement(s["inputs_json"].text()?.ifEmpty { null } ?: "{}") as? JsonObject) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap() // left empty: the validator reports the missing inputs
        }
        val id = s["id"].text() ?: ""
        Step(
            id = id,
            action = s["action"].text() ?: "",
            title = s["title"].text()?.ifEmpty { null } ?: id,
            inputs = inputs,
            dependsOn = s["depends_on"].arr().mapNotNull { it.text() },
            requiresApproval = s["requires_approval"].text() == "true",
        )
    }
    val constants = linkedMapOf<String, JsonPrimitive>()
    for (c in out["constants"].arr().mapNotNull { it.obj() }) {
        val name = c["name"].text() ?: continue
        val value = c["value"].str()
        constants[name] = if (Regex("""^\d+(\.\d+)?$""").matches(value.trim())) numJson(value.trim().toDouble()) else JsonPrimitive(value)
    }
    val variables = out["variables"].arr().mapNotNull { it.obj() }.map { v ->
        val conf = v["confidence"].asNumber() ?: v["confidence"].str().toDoubleOrNull()
        VariableSpec(
            name = v["name"].text() ?: "",
            kind = KINDS[v["kind"].text()] ?: VariableKind.INPUT,
            type = v["type"].text()?.takeIf { it in TYPES } ?: "string",
            demonstratedValue = v["demonstratedValue"].str(),
            source = v["source"].text() ?: "",
            confidence = max(0.0, min(1.0, if (conf == null || conf == 0.0 || conf.isNaN()) 0.5 else conf)),
            rationale = v["rationale"].text() ?: "",
        )
    }
    val trig = out["trigger"].obj()
    val triggerType = when (trig?.get("type").text()) {
        "photo" -> TriggerType.PHOTO
        "manual" -> TriggerType.MANUAL
        else -> TriggerType.SHARED_MESSAGE
    }
    val workflow = Workflow(
        id = "wf-${trace.scenario.wire()}",
        name = out["name"].text()?.ifEmpty { null } ?: "Learned workflow",
        version = 1,
        scenario = trace.scenario,
        trigger = WorkflowTrigger(triggerType, trig?.get("description").text() ?: ""),
        constants = constants,
        variables = variables,
        steps = steps,
        createdAt = now,
        sourceTraceId = trace.id,
    )
    val clarifications = out["clarifications"].arr().mapNotNull { it.obj() }.mapIndexed { i, c ->
        val field = c["field"].text()
        Clarification(
            id = "clar-${field?.ifEmpty { null } ?: i}",
            question = c["question"].text() ?: "",
            options = c["options"].arr().mapNotNull { it.text() },
            field = field,
        )
    }
    return Proposal(workflow, clarifications, out["reasoning"].arr().mapNotNull { it.text() })
}

// ───────────── Clarifications at compile time ─────────────

private val CONFIRM = Regex("^(yes|keep|ok|haan|theek)", RegexOption.IGNORE_CASE)
private val WANTS_CONSTANT = Regex("always|fixed|constant|same|hamesha", RegexOption.IGNORE_CASE)
private val WANTS_LOOKUP = Regex("catalog|look ?up", RegexOption.IGNORE_CASE)

/**
 * Apply the user's answer to a compile-time clarification and return the next version of the workflow.
 * For "is this price fixed or looked up?":
 *   - "catalogue" keeps the catalog.lookup step (confidence → 1)
 *   - "always ₹499" replaces it with a constant and removes the lookup step
 */
fun applyClarification(wf: Workflow, c: Clarification, now: Long = System.currentTimeMillis()): Workflow {
    var next = wf.copy(version = wf.version + 1, createdAt = now)
    val answer = (c.answer ?: "").trim()

    // "Which sheet should I write to?" → retarget the row step.
    if (c.field == "sheet" && answer.isNotEmpty()) {
        return next.copy(steps = next.steps.map {
            if (it.action == ActionId.SHEET_APPEND_ROW) it.copy(inputs = it.inputs + ("sheet" to js(answer))) else it
        })
    }

    val variable = next.variables.firstOrNull { it.name == c.field } ?: return next
    fun replaceVar(v: VariableSpec) = next.variables.map { if (it.name == variable.name) v else it }

    // A constant the user confirmed or corrected (e.g. which email gets the reimbursement draft).
    if (variable.kind == VariableKind.CONSTANT && c.field != null && c.field in next.constants) {
        var v = variable
        if (answer.isNotEmpty() && !CONFIRM.containsMatchIn(answer)) {
            next = next.copy(constants = next.constants + (c.field to JsonPrimitive(answer)))
            v = v.copy(demonstratedValue = answer)
        }
        v = v.copy(confidence = 1.0, rationale = "${v.rationale} Confirmed by you.".trim())
        return next.copy(variables = replaceVar(v))
    }

    val wantsConstant = WANTS_CONSTANT.containsMatchIn(answer) && !WANTS_LOOKUP.containsMatchIn(answer)
    val lookup = next.steps.firstOrNull { it.action == ActionId.CATALOG_LOOKUP }
    if (variable.kind == VariableKind.LOOKUP && wantsConstant && lookup != null) {
        val value = parseAmount(answer) ?: parseAmount(variable.demonstratedValue) ?: 0.0
        next = next.copy(constants = next.constants + (variable.name to numJson(value)))
        val productRef = (lookup.inputs["product"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val rewrite = { s: String ->
            s.replace("{{${lookup.id}.unit_price}}", "{{const.${variable.name}}}")
                .replace("{{${lookup.id}.matched_name}}", productRef)
                .replace("{{${lookup.id}.sku}}", "")
        }
        // No catalogue item any more, so no stock to check either.
        next = removeStep(withoutStockGuards(next), lookup.id, rewrite)
        val shown = jsNumber(value)
        return next.copy(variables = replaceVar(variable.copy(
            kind = VariableKind.CONSTANT, source = "fixed value (you chose)", demonstratedValue = "₹$shown", confidence = 1.0,
            rationale = "You said the price is always ₹$shown, so the catalogue is not checked.",
        )))
    }
    return next.copy(variables = replaceVar(variable.copy(
        confidence = 1.0, rationale = "${variable.rationale} Confirmed by you: \"$answer\".".trim(),
    )))
}

/** Remove a step, rewriting references to it and handing its dependencies to its dependents. */
private fun removeStep(wf: Workflow, id: String, rewrite: (String) -> String): Workflow {
    val removed = wf.steps.first { it.id == id }
    val deps = dependencies(wf)
    val steps = wf.steps.filter { it.id != id }.map { step ->
        val dependedOnIt = deps[step.id]?.contains(id) == true
        val inputs = step.inputs.mapValues { mapStrings(it.value, rewrite) }
        val dependsOn = if (dependedOnIt) (step.dependsOn.filter { it != id } + removed.dependsOn).distinct() else step.dependsOn
        step.copy(inputs = inputs, dependsOn = dependsOn)
    }
    return wf.copy(steps = steps)
}
