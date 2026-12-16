package com.naanstop.kriyanta.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.naanstop.kriyanta.AppGraph
import com.naanstop.kriyanta.core.Clarification
import com.naanstop.kriyanta.core.CompileResult
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.Run
import com.naanstop.kriyanta.core.RunTrigger
import com.naanstop.kriyanta.core.ScenarioId
import com.naanstop.kriyanta.core.TriggerType
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.data.AppData
import com.naanstop.kriyanta.data.Samples
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TeachStatus { Idle, Compiling, Done, Error }

data class TeachState(
    val status: TeachStatus = TeachStatus.Idle,
    val taughtBy: String = "demonstration",
    val trace: DemoTrace? = null,
    val narration: String = "",
    val result: CompileResult? = null,
    val error: String? = null,
    val savedVersion: Int? = null,
)

/** Something shared into Kriyanta that still needs a workflow picked (text) or is ready to run (image). */
data class Incoming(val payload: String, val image: Boolean)

class KriyantaViewModel : ViewModel() {
    private val _teach = MutableStateFlow(TeachState())
    val teach: StateFlow<TeachState> = _teach.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /** A run to open (from a notification deep link). The nav host consumes it. */
    val openRun = MutableStateFlow<String?>(null)
    /** Open the Teach tab (the recording notification was tapped). */
    val openTeach = MutableStateFlow(false)
    /** Shared text waiting for a workflow choice. */
    val incoming = MutableStateFlow<Incoming?>(null)

    private var compileJob: Job? = null

    fun say(text: String) { _messages.tryEmit(text) }

    private val offline get() = AppData.settings.settings.value.offline

    fun compileTrace(trace: DemoTrace, taughtBy: String = if (trace.events.any { it.type.name == "SCREEN_TEXT" }) "screen" else "demonstration") {
        compileJob?.cancel()
        _teach.value = TeachState(TeachStatus.Compiling, taughtBy, trace, trace.narration)
        compileJob = viewModelScope.launch {
            runCatching { AppGraph.engine.compileFromTrace(trace, offline) }
                .onSuccess { r -> _teach.update { it.copy(status = TeachStatus.Done, result = r, taughtBy = r.taughtBy.ifEmpty { taughtBy }) } }
                .onFailure { e -> fail(e) }
        }
    }

    fun compileNarration(text: String, scenario: ScenarioId? = null) {
        compileJob?.cancel()
        _teach.value = TeachState(TeachStatus.Compiling, "voice", null, text)
        compileJob = viewModelScope.launch {
            runCatching { AppGraph.engine.compileFromNarration(text, scenario, offline) }
                .onSuccess { r -> _teach.update { it.copy(status = TeachStatus.Done, result = r) } }
                .onFailure { e -> fail(e) }
        }
    }

    private fun fail(e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) return
        Log.e("Kriyanta", "compile failed", e)
        _teach.update { it.copy(status = TeachStatus.Error, error = e.message ?: "Something went wrong while learning") }
    }

    fun answerCompile(c: Clarification, answer: String) {
        val r = _teach.value.result ?: return
        val answered = c.copy(answer = answer)
        val wf = runCatching { AppGraph.engine.applyClarification(r.workflow, answered) }.getOrElse { say(it.message ?: "Could not apply that"); return }
        val issues = runCatching { AppGraph.engine.validate(wf) }.getOrDefault(r.issues)
        _teach.update {
            it.copy(result = r.copy(workflow = wf, issues = issues, clarifications = r.clarifications.map { x -> if (x.id == c.id) answered else x }))
        }
    }

    /** Saves the learned workflow (as a new version when an earlier one exists) and returns what was saved. */
    fun saveLearned(): Workflow? {
        val r = _teach.value.result ?: return null
        val repo = AppData.workflows
        val prev = repo.versions(r.workflow.id).maxOfOrNull { it.version } ?: 0
        val wf = if (prev >= r.workflow.version) r.workflow.copy(version = prev + 1) else r.workflow
        repo.save(wf)
        _teach.update { it.copy(savedVersion = wf.version, result = r.copy(workflow = wf)) }
        AppData.settings.update { s -> if (s.autoWorkflowId == null && wf.scenario == ScenarioId.ORDERS) s.copy(autoWorkflowId = wf.id) else s }
        return wf
    }

    @Volatile private var finishing = false

    /** Ends a screen-recording session (from the Stop button or the notification) and compiles it once. */
    fun finishRecording(onDone: () -> Unit) {
        if (finishing) return
        finishing = true
        viewModelScope.launch {
            try {
                val trace = AppGraph.screenTeach.stop()
                if (trace.events.isEmpty()) { say("Nothing was recorded. Try again, or teach by voice."); return@launch }
                compileTrace(trace, "screen")
                onDone()
            } catch (e: Exception) {
                say(e.message ?: "Could not stop the recording")
            } finally { finishing = false }
        }
    }

    /** A receipt photo shared into Kriyanta: run the expenses workflow on it (learning it from the sample first if needed). */
    fun runImage(uri: String, onRun: (String) -> Unit) {
        viewModelScope.launch {
            var wf = AppData.workflows.all.value.firstOrNull { it.scenario == ScenarioId.EXPENSES }
            if (wf == null) {
                say("Learning the expenses task from the sample first…")
                val trace = Samples.traces[ScenarioId.EXPENSES] ?: return@launch
                val r = runCatching { AppGraph.engine.compileFromTrace(trace, offline) }.getOrElse { say(it.message ?: "Could not learn expenses"); return@launch }
                wf = r.workflow
                AppData.workflows.save(wf)
            }
            startRun(wf, uri, "share")?.let(onRun)
        }
    }

    fun resetTeach() { compileJob?.cancel(); _teach.value = TeachState() }

    /** Starts a run and returns its id, or null (with a message) when the engine refuses. */
    fun startRun(wf: Workflow, payload: String, source: String = "manual"): String? {
        val type = if (Samples.isImagePayload(payload)) TriggerType.PHOTO else TriggerType.SHARED_MESSAGE
        return runCatching {
            val ctl = AppGraph.engine.startRun(wf, RunTrigger(type, payload, source), offline)
            runCatching { com.naanstop.kriyanta.integrations.RunNotifier.watch(ctl) }
            ctl.runId
        }
            .onFailure { Log.e("Kriyanta", "startRun failed", it); say(it.message ?: "Could not start the run") }
            .getOrNull()
    }

    /** Live run: the controller's flow while it is in memory, otherwise the checkpoint (resumed if unfinished). */
    fun runFlow(runId: String): Flow<Run?> = flow {
        val engine = AppGraph.engine
        var ctl = runCatching { engine.controller(runId) }.getOrNull()
        if (ctl == null) {
            val saved = AppData.runs.load(runId)
            if (saved != null && !saved.state.finished) {
                val wf = AppData.workflows.version(saved.workflowId, saved.workflowVersion) ?: AppData.workflows.get(saved.workflowId)
                if (wf != null) ctl = runCatching { engine.resume(runId, wf) }.getOrNull()
            }
        }
        if (ctl != null) ctl.run.collect { emit(it) } else AppData.runs.flowOf(runId).collect { emit(it) }
    }

    fun approve(runId: String, stepId: String) = control(runId) { it.approve(stepId) }
    fun reject(runId: String, stepId: String) = control(runId) { it.reject(stepId) }
    fun answer(runId: String, text: String) = control(runId) { it.answer(text) }
    fun cancel(runId: String) = control(runId) { it.cancel() }

    private fun control(runId: String, f: (com.naanstop.kriyanta.core.RunController) -> Unit) {
        val ctl = runCatching { AppGraph.engine.controller(runId) }.getOrNull()
            ?: AppData.runs.load(runId)?.let { saved ->
                val wf = AppData.workflows.version(saved.workflowId, saved.workflowVersion) ?: AppData.workflows.get(saved.workflowId)
                wf?.let { runCatching { AppGraph.engine.resume(runId, it) }.getOrNull() }
            }
        if (ctl == null) { say("This run is no longer active"); return }
        runCatching { f(ctl) }.onFailure { say(it.message ?: "That did not work") }
    }

    fun workflowFor(run: Run): Workflow? =
        AppData.workflows.version(run.workflowId, run.workflowVersion) ?: AppData.workflows.get(run.workflowId)

    fun resetDemo() {
        AppData.world.reset()
        AppData.runs.reset()
        AppData.workflows.reset()
        AppData.settings.update { it.copy(autoTrigger = false, autoWorkflowId = null) }
        resetTeach()
    }
}
