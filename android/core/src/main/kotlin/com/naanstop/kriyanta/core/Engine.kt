package com.naanstop.kriyanta.core

import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Creates the Kriyanta engine. Runs are launched in [scope] (use an app-level scope so they outlive screens).
 *
 * @param latestVersion the newest saved version of a workflow id (0 if none), so a re-taught workflow becomes
 *   version n+1. The app passes `{ AppGraph.workflows.get(it)?.version ?: 0 }`.
 * @param latencyMs artificial per-step delay so the live graph animates (the web uses 250..600 ms). Tests pass 0..0.
 * @param deviceAi an AI model running on the phone itself. Used when the cloud [ai] is skipped (offline mode) or
 *   fails, before the rule-based fallbacks. Its answers go through the same checks as Gemini's.
 */
fun createEngine(
    world: WorldPort,
    effects: PlatformEffects,
    ai: AiPort?,
    store: RunStore,
    scope: CoroutineScope,
    clock: () -> Long = System::currentTimeMillis,
    latestVersion: (workflowId: String) -> Int = { 0 },
    latencyMs: LongRange = 250L..600L,
    deviceAi: AiPort? = null,
): KriyantaEngine = EngineImpl(world, effects, ai, store, scope, clock, latestVersion, latencyMs, deviceAi)

internal class EngineImpl(
    private val world: WorldPort,
    effects: PlatformEffects,
    private val ai: AiPort?,
    private val store: RunStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    latestVersion: (String) -> Int,
    private val latencyMs: LongRange,
    deviceAi: AiPort? = null,
) : KriyantaEngine {
    internal val connectors = Connectors(world, effects, ai, store, clock, deviceAi)
    private val compiler = Compiler(world, ai, clock, latestVersion, deviceAi)
    private val controllers = ConcurrentHashMap<String, Executor>()

    override val actions: Map<String, ActionSpec> = Registry.ACTIONS
    override fun validate(workflow: Workflow): List<ValidationIssue> = validateWorkflow(workflow)
    override fun topoLevels(workflow: Workflow): List<List<String>> = com.naanstop.kriyanta.core.topoLevels(workflow)
    override fun dependencies(workflow: Workflow): Map<String, Set<String>> = com.naanstop.kriyanta.core.dependencies(workflow)

    override suspend fun compileFromTrace(trace: DemoTrace, offline: Boolean): CompileResult = compiler.fromTrace(trace, offline)

    override suspend fun compileFromNarration(text: String, scenario: ScenarioId?, offline: Boolean): CompileResult =
        compiler.fromNarration(text, scenario, offline)

    override fun applyClarification(workflow: Workflow, clarification: Clarification): Workflow =
        com.naanstop.kriyanta.core.applyClarification(workflow, clarification, clock())

    override fun startRun(workflow: Workflow, trigger: RunTrigger, offline: Boolean): RunController {
        val now = clock()
        val runId = "run-${now.base36()}-${(1..4).map { "0123456789abcdefghijklmnopqrstuvwxyz"[Random.nextInt(36)] }.joinToString("")}"
        val run = Run(
            id = runId,
            workflowId = workflow.id,
            workflowVersion = workflow.version,
            state = RunState.CREATED,
            trigger = trigger,
            steps = workflow.steps.associate { it.id to StepRun(it.id, StepState.PENDING) },
            log = listOf(LogEntry(now, "info", null, "Run created for \"${workflow.name}\" v${workflow.version}")),
            startedAt = now,
        )
        store.save(run)
        return launch(workflow, run, offline, resumed = false)
    }

    override fun controller(runId: String): RunController? = controllers[runId]

    override fun resume(runId: String, workflow: Workflow): RunController? {
        controllers[runId]?.let { return it }
        val saved = store.load(runId) ?: return null
        if (isTerminal(saved.state)) return null
        // Idempotency keys include the version: resuming under another version could repeat side effects.
        if (saved.workflowId != workflow.id || saved.workflowVersion != workflow.version) return null
        val now = clock()
        val run = saved.copy(
            state = RunState.RUNNING, // not the checkpointed WAITING_*: nothing is waiting until the step runs again
            clarification = null,
            steps = saved.steps.mapValues { (_, s) -> if (s.state in RESUME_KEEP) s else s.copy(state = StepState.PENDING) },
            log = saved.log + LogEntry(now, "info", null, "Resumed from checkpoint"),
        )
        store.save(run)
        return launch(workflow, run, offline = false, resumed = true)
    }

    private fun launch(workflow: Workflow, run: Run, offline: Boolean, resumed: Boolean): RunController {
        val executor = Executor(
            workflow, run, connectors.table, store, clock, offline || ai == null, latencyMs, resumed,
            onFinished = { controllers.remove(it) },
        )
        controllers[run.id] = executor
        return executor.start(scope)
    }

    private companion object {
        val RESUME_KEEP = setOf(StepState.SUCCEEDED, StepState.DEDUPLICATED, StepState.SKIPPED, StepState.FAILED)
    }
}
