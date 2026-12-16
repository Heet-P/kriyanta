package com.naanstop.kriyanta

import android.content.Intent
import com.naanstop.kriyanta.core.AiPort
import com.naanstop.kriyanta.core.DemoTrace
import com.naanstop.kriyanta.core.KriyantaEngine
import com.naanstop.kriyanta.core.PlatformEffects
import com.naanstop.kriyanta.core.RunStore
import com.naanstop.kriyanta.core.Workflow
import com.naanstop.kriyanta.core.WorldPort
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonPrimitive

/*
 * The one place the agents' work meets. Contract owned by the orchestrator; each lateinit is filled in
 * KriyantaApp.onCreate (UI agent wires it). Additive changes only, logged in docs/ANDROID_CHANGES.md.
 *
 *   world, runs, ai, workflows, settings  → UI agent (package data/)
 *   effects                               → Integrations agent (package integrations/)
 *   engine                                → Core agent (core module, created with createEngine(...))
 *   sheetMirror, screenTeach              → Capture agent (packages sheets/, capture/)
 */
object AppGraph {
    lateinit var world: WorldPort
    lateinit var runs: RunStore
    lateinit var ai: AiPort
    lateinit var effects: PlatformEffects
    lateinit var engine: KriyantaEngine
    lateinit var workflows: WorkflowRepository
    lateinit var settings: SettingsRepository
    lateinit var screenTeach: ScreenTeach
    /** Set when the user connected a Google Sheet; the world mirrors every appended row there. */
    @Volatile var sheetMirror: SheetMirror? = null
}

/** Learned workflows, latest version per id plus history (for rollback). */
interface WorkflowRepository {
    val all: StateFlow<List<Workflow>>
    fun save(workflow: Workflow)
    fun get(id: String): Workflow?
    fun versions(id: String): List<Workflow>
    fun delete(id: String)
}

data class Settings(
    val offline: Boolean = false,
    /** Run the matching workflow automatically when a WhatsApp notification looks like an order. */
    val autoTrigger: Boolean = false,
    /** Which workflow the WhatsApp watcher runs. */
    val autoWorkflowId: String? = null,
    val googleSheetId: String? = null,
    val googleAccount: String? = null,
)

interface SettingsRepository {
    val settings: StateFlow<Settings>
    fun update(transform: (Settings) -> Settings)
}

/** Mirrors local sheet rows into a real Google Sheet (tab = sheet name). */
interface SheetMirror {
    suspend fun append(sheet: String, columns: List<String>, row: Map<String, JsonPrimitive>)
}

/**
 * Teach by screen recording: the user does the task in real apps (WhatsApp, Sheets, ...) while Kriyanta records
 * the screen with consent. Frames are read on the device with ML Kit and become SCREEN_TEXT events.
 */
interface ScreenTeach {
    val state: StateFlow<ScreenTeachState>
    /** Intent for MediaProjectionManager.createScreenCaptureIntent(); launch it, then pass the result to start(). */
    fun consentIntent(): Intent
    fun start(resultCode: Int, data: Intent, scenario: com.naanstop.kriyanta.core.ScenarioId)
    fun addNarration(text: String)
    /** Stops recording and returns the trace (frames already OCR'd and de-duplicated). */
    suspend fun stop(): DemoTrace
}

data class ScreenTeachState(val recording: Boolean = false, val frames: Int = 0, val lastApp: String? = null, val startedAt: Long? = null)
