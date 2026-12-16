package com.naanstop.kriyanta.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random

/*
 * Deterministic DAG executor. Port of app/src/engine/execute.ts.
 *
 *   validate → Kahn levels → run each level concurrently → per step:
 *   resolve {{refs}} → idempotency check (side effects) → approval gate →
 *   connector with retry + exponential backoff → checkpoint into the RunStore.
 *
 * Every state change goes to the controller's StateFlow and is saved to the RunStore, so the UI only collects,
 * and an interrupted run can be resumed from its checkpoint.
 */

private val DEFAULT_RETRY = RetryPolicy(max = 2, backoffMs = 400)
private val FINISHED = setOf(StepState.SUCCEEDED, StepState.DEDUPLICATED, StepState.SKIPPED, StepState.FAILED)
private val OK = setOf(StepState.SUCCEEDED, StepState.DEDUPLICATED)

fun isTerminal(state: RunState): Boolean =
    state == RunState.COMPLETED || state == RunState.FAILED || state == RunState.CANCELLED || state == RunState.PARTIALLY_COMPLETED

/** True for COMPLETED, FAILED, CANCELLED and PARTIALLY_COMPLETED (same as [isTerminal]). */
val RunState.finished: Boolean get() = isTerminal(this)

internal class Executor(
    private val wf: Workflow,
    initial: Run,
    private val connectors: Map<String, Connector>,
    private val store: RunStore,
    private val clock: () -> Long,
    private val offline: Boolean,
    private val latencyMs: LongRange,
    private val resumed: Boolean,
    private val onFinished: (String) -> Unit,
) : RunController {
    override val runId: String = initial.id
    private val lock = Any()
    private val state = MutableStateFlow(initial)
    override val run: StateFlow<Run> = state.asStateFlow()

    private val approvals = LinkedHashMap<String, CompletableDeferred<Boolean?>>()
    private var pendingInput: CompletableDeferred<String?>? = null
    private val retrying = mutableSetOf<String>()
    private val halted = mutableSetOf<String>()
    private val overrides = LinkedHashMap<String, JsonElement>() // "stepId:input.path" → answered value
    @Volatile private var cancelled = false
    private lateinit var job: Deferred<Run>

    fun start(scope: CoroutineScope): Executor {
        job = scope.async { execute() }
        return this
    }

    override suspend fun await(): Run = job.await()

    // ── public commands ──

    override fun approve(stepId: String) = decide(stepId, true)
    override fun reject(stepId: String) = decide(stepId, false)

    private fun decide(stepId: String, ok: Boolean) {
        val d = synchronized(lock) { approvals.remove(stepId) } ?: return
        log(if (ok) "Approved by you" else "Rejected by you", if (ok) "info" else "warn", stepId)
        d.complete(ok)
    }

    override fun answer(text: String) {
        val pending = synchronized(lock) { pendingInput.also { pendingInput = null } } ?: return
        pending.complete(text)
    }

    override fun cancel() {
        val (decisions, input) = synchronized(lock) {
            if (cancelled) return
            cancelled = true
            val d = approvals.values.toList()
            approvals.clear()
            val p = pendingInput
            pendingInput = null
            d to p
        }
        log("Run cancelled", "warn")
        decisions.forEach { it.complete(null) }
        input?.complete(null)
    }

    // ── run loop ──

    private suspend fun execute(): Run {
        try {
            if (!resumed) {
                val issues = validateWorkflow(wf)
                if (hasErrors(issues)) {
                    for (i in issues.filter { it.severity == "error" }) log("${i.code}: ${i.message}", "error", i.stepId)
                    return finish(RunState.FAILED)
                }
                setState(RunState.VALIDATED)
                log("Validated: ${wf.steps.size} steps, allowlisted actions, no cycles")
            }
            setState(RunState.RUNNING)
            val deps = dependencies(wf)
            for (level in topoLevels(wf)) {
                if (cancelled) break
                coroutineScope { level.map { id -> async { runStep(id, deps) } }.awaitAll() }
            }
            return finish(null)
        } catch (e: CancellationException) {
            throw e // the process / scope is going away: keep the checkpoint for resume()
        } catch (e: Exception) {
            log("Engine error: ${e.message ?: e.toString()}", "error")
            return finish(RunState.FAILED)
        }
    }

    private fun finish(forced: RunState?): Run {
        val current = state.value
        var result = forced ?: RunState.COMPLETED
        if (forced == null) {
            val states = current.steps.values.map { it.state }
            result = when {
                cancelled -> RunState.CANCELLED
                StepState.FAILED in states -> RunState.FAILED
                StepState.SKIPPED in states -> RunState.PARTIALLY_COMPLETED
                else -> RunState.COMPLETED
            }
        }
        patch { r ->
            r.copy(
                state = result,
                clarification = null,
                finishedAt = clock(),
                steps = if (cancelled) r.steps.mapValues { (_, s) -> if (s.state in FINISHED) s else s.copy(state = StepState.SKIPPED) } else r.steps,
            )
        }
        log("Run ${result.name.lowercase().replaceFirst('_', ' ')}", if (result == RunState.FAILED) "error" else "info")
        onFinished(runId)
        return state.value
    }

    private suspend fun runStep(id: String, deps: Map<String, Set<String>>) {
        val step = wf.steps.first { it.id == id }
        if (stepRun(id).state in FINISHED) return // resumed run: already done

        val blocked = (deps[id] ?: emptySet()).firstOrNull { d -> state.value.steps[d]?.state !in OK }
        if (cancelled || id in halted || blocked != null) {
            patchStep(id) { it.copy(state = StepState.SKIPPED, finishedAt = clock()) }
            if (blocked != null && id !in halted) log("Skipped because \"$blocked\" did not complete", "warn", id)
            return
        }

        patchStep(id) { it.copy(state = StepState.READY) }
        sleep()
        while (true) {
            if (cancelled) return
            patchStep(id) { it.copy(state = StepState.RUNNING, startedAt = it.startedAt ?: clock(), error = null) }
            val inputs = resolveInputs(step)
            patchStep(id) { it.copy(resolvedInputs = inputs) }

            // Idempotency: a side effect that already happened is not repeated (checked before asking for approval).
            val spec = Registry.ACTIONS.getValue(step.action)
            var key: String? = null
            if (spec.sideEffect) {
                key = idempotencyKey(wf.id, wf.version, id, JsonObject(inputs))
                val k = key
                patchStep(id) { it.copy(idempotencyKey = k) }
                val prior = store.ledgerGet(key)
                if (prior != null) {
                    patchStep(id) { it.copy(state = StepState.DEDUPLICATED, output = prior, finishedAt = clock()) }
                    log("Already done in an earlier run (key ${key.take(10)}…): not repeated", "info", id)
                    return
                }
            }

            if (step.requiresApproval) {
                val ok = waitForApproval(id) ?: return // cancelled
                if (!ok) {
                    patchStep(id) { it.copy(state = StepState.SKIPPED, finishedAt = clock()) }
                    return
                }
                patchStep(id) { it.copy(state = StepState.RUNNING) }
            }

            val result = try {
                callWithRetry(step, JsonObject(inputs))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.toString()
                patchStep(id) { it.copy(state = StepState.FAILED, error = msg, finishedAt = clock()) }
                log("Failed: $msg", "error", id)
                return
            }

            when (result) {
                is ConnectorResult.NeedsInput -> {
                    if (!askUser(step, result)) return // cancelled
                    continue // re-run the step with the answer in place
                }
                is ConnectorResult.Halt -> {
                    synchronized(lock) { halted.addAll(descendants(wf, id)) }
                    log(result.reason, "warn", id)
                }
                is ConnectorResult.Done -> Unit
            }
            val output = when (result) {
                is ConnectorResult.Done -> result.output
                is ConnectorResult.Halt -> result.output
                else -> emptyMap()
            }
            patchStep(id) { it.copy(state = StepState.SUCCEEDED, output = output, finishedAt = clock()) }
            if (key != null) store.ledgerPut(key, output)
            return
        }
    }

    private suspend fun callWithRetry(step: Step, inputs: JsonObject): ConnectorResult {
        val policy = step.retry ?: DEFAULT_RETRY
        val connector = connectors[step.action] ?: throw PermanentError("No connector for ${step.action}")
        val ctx = ConnectorContext(
            runId = runId, workflow = wf, stepId = step.id, trigger = state.value.trigger.payload, offline = offline,
            run = { state.value }, log = { m, level -> log(m, level, step.id) },
        )
        var attempt = 1
        while (true) {
            patchStep(step.id) { it.copy(attempts = it.attempts + 1) }
            try {
                val result = connector(inputs, ctx)
                if (synchronized(lock) { retrying.remove(step.id) }) refreshState()
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is PermanentError || attempt > policy.max || cancelled) {
                    if (synchronized(lock) { retrying.remove(step.id) }) refreshState()
                    throw e
                }
                val wait = policy.backoffMs * (1L shl (attempt - 1))
                synchronized(lock) { retrying.add(step.id) }
                patchStep(step.id) { it.copy(state = StepState.RETRYING) }
                refreshState()
                log("Attempt $attempt failed (${e.message ?: e.toString()}). Retrying in $wait ms", "warn", step.id)
                if (wait > 0) delay(wait)
                patchStep(step.id) { it.copy(state = StepState.RUNNING) }
                attempt++
            }
        }
    }

    // ── pauses ──

    private suspend fun waitForApproval(stepId: String): Boolean? {
        patchStep(stepId) { it.copy(state = StepState.WAITING_APPROVAL) }
        log("Waiting for your approval", "info", stepId)
        val decision = CompletableDeferred<Boolean?>()
        synchronized(lock) {
            if (cancelled) return null
            approvals[stepId] = decision
        }
        refreshState()
        val ok = decision.await()
        refreshState()
        return ok
    }

    /** Pause in WAITING_FOR_INPUT; when answered, write the value where the step reads it. */
    private suspend fun askUser(step: Step, need: ConnectorResult.NeedsInput): Boolean {
        val raw = getPath(JsonObject(step.inputs), need.input.split("."))
        val ref = singleRef(raw)
        val type = if (ref != null) refType(ref) else "string"
        var question = need.question

        while (true) {
            val clarification = Clarification(
                id = "$runId:${step.id}:${clock().base36()}",
                question = question,
                options = need.options,
                field = ref?.raw ?: "${step.id}.${need.input}",
            )
            patchStep(step.id) { it.copy(state = StepState.WAITING_INPUT) }
            patch { it.copy(clarification = clarification) }
            log("Asked: $question", "info", step.id)
            val answer = CompletableDeferred<String?>()
            synchronized(lock) {
                if (cancelled) return false
                pendingInput = answer
            }
            refreshState()
            val text = answer.await()
            patch { it.copy(clarification = null) }
            if (text == null) return false

            val value = coerce(text, type)
            if (value == null) {
                log("\"$text\" is not a valid $type", "warn", step.id)
                question = "${need.question} (please answer with ${if (type == "integer") "a number" else "a valid $type"})"
                continue
            }
            log("You answered: ${value.str()}", "info", step.id)
            if (ref != null && ref.root != "trigger" && ref.root != "const" && ref.path.size == 1) {
                patchOutput(ref.root, ref.path[0], value)
            } else {
                synchronized(lock) { overrides["${step.id}:${need.input}"] = value }
            }
            refreshState()
            return true
        }
    }

    /** The answer becomes the upstream output (checkpointed), so every later step sees it too. */
    private fun patchOutput(stepId: String, field: String, value: JsonElement) {
        patch { r ->
            val prev = r.steps[stepId] ?: StepRun(stepId, StepState.SUCCEEDED)
            val output = LinkedHashMap(prev.output ?: emptyMap())
            output[field] = value
            val missing = output["missing"]
            if (missing is JsonArray) output["missing"] = JsonArray(missing.filter { it.str() != field })
            r.copy(steps = r.steps + (stepId to prev.copy(output = output)))
        }
    }

    private fun refType(ref: Ref): String {
        val target = wf.steps.firstOrNull { it.id == ref.root } ?: return "string"
        if (target.action == ActionId.AI_EXTRACT) {
            val t = (target.inputs["schema"] as? JsonObject)?.get(ref.path.firstOrNull() ?: "")
            return if (t is JsonPrimitive && t.isString) t.content else "string"
        }
        val t = Registry.ACTIONS[target.action]?.outputs?.get(ref.path.firstOrNull() ?: "")
        return if (t == "integer" || t == "number") t else "string"
    }

    // ── data plumbing ──

    private fun resolveInputs(step: Step): Map<String, JsonElement> {
        val r = state.value
        val payload = r.trigger.payload
        val trigger = jsonOf(
            "message" to js(payload), "payload" to js(payload), "image_ref" to js(payload),
            "sender" to js(parseSharedMessage(payload).sender ?: ""),
        )
        val constants = JsonObject(wf.constants)
        val resolved = resolveValue(JsonObject(step.inputs)) { ref ->
            when (ref.root) {
                "trigger" -> getPath(trigger, ref.path)
                "const" -> getPath(constants, ref.path)
                else -> getPath(r.steps[ref.root]?.output?.let { JsonObject(it) }, ref.path)
            }
        } as JsonObject
        var out: JsonElement = resolved
        val ov = synchronized(lock) { overrides.toList() }
        for ((key, value) in ov) {
            val stepId = key.substringBefore(':')
            val path = key.substringAfter(':')
            if (stepId == step.id) out = setPath(out as JsonObject, path.split("."), value)
        }
        return (out as JsonObject).toMap()
    }

    private fun setPath(obj: JsonObject, path: List<String>, value: JsonElement): JsonObject {
        val m = LinkedHashMap<String, JsonElement>(obj)
        if (path.size == 1) m[path[0]] = value
        else m[path[0]] = setPath(m[path[0]] as? JsonObject ?: JsonObject(emptyMap()), path.drop(1), value)
        return JsonObject(m)
    }

    private fun stepRun(id: String): StepRun = state.value.steps[id] ?: StepRun(id, StepState.PENDING)

    private fun patch(fn: (Run) -> Run) {
        synchronized(lock) {
            val next = fn(state.value)
            state.value = next
            store.save(next)
        }
    }

    private fun patchStep(stepId: String, fn: (StepRun) -> StepRun) =
        patch { r -> r.copy(steps = r.steps + (stepId to fn(r.steps[stepId] ?: StepRun(stepId, StepState.PENDING)))) }

    private fun setState(s: RunState) = patch { r -> if (r.state == s) r else r.copy(state = s) }

    /** Run state follows what the run is waiting on: input > approval > retry > running. */
    private fun refreshState() {
        synchronized(lock) {
            if (cancelled || isTerminal(state.value.state)) return
            setState(
                when {
                    pendingInput != null -> RunState.WAITING_FOR_INPUT
                    approvals.isNotEmpty() -> RunState.WAITING_FOR_APPROVAL
                    retrying.isNotEmpty() -> RunState.RETRYING
                    else -> RunState.RUNNING
                },
            )
        }
    }

    private fun log(message: String, level: String = "info", stepId: String? = null) {
        patch { r -> r.copy(log = r.log + LogEntry(clock(), level, stepId, message)) }
    }

    private suspend fun sleep() {
        val ms = if (latencyMs.last <= latencyMs.first) latencyMs.first else Random.nextLong(latencyMs.first, latencyMs.last + 1)
        if (ms > 0) delay(ms)
    }
}
