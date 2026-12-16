package com.naanstop.kriyanta.core

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/*
 * Ports: what the pure-Kotlin engine needs from the Android app. The core module implements the
 * engine (KriyantaEngine) against these interfaces; the app module implements the interfaces.
 * Additive changes only; log them in docs/ANDROID_CHANGES.md.
 */

/** The data the connectors read and write. App: JSON files in filesDir (+ optional Google Sheets mirror). */
interface WorldPort {
    val shopName: String
    fun catalog(): List<CatalogItem>
    fun sheet(name: String): Sheet?
    /** Appends and returns the 1-based row number. */
    suspend fun appendRow(sheet: String, row: Map<String, JsonPrimitive>): Int
    fun saveInvoice(invoice: Invoice)
    fun invoices(): List<Invoice>
    fun saveDraft(draft: Draft)
    fun drafts(): List<Draft>
    fun markDraftSent(id: String)
    fun addCalendarEvent(event: CalendarEvent)
    /** Saved phone number for a sender name (the phone's contact book / earlier chats), if known. */
    fun phoneFor(sender: String): String?
    /** Changes an item's stock by [delta] (never below 0) and returns the new count; null if its stock is not tracked. */
    fun adjustStock(sku: String, delta: Int): Int?
}

/** Things only the phone can do. App: integrations package. Engine connectors call these. */
interface PlatformEffects {
    /** Renders a real PDF invoice and returns its absolute file path. */
    suspend fun renderInvoicePdf(invoice: Invoice): String
    /** On-device OCR (ML Kit) of an image URI or file path. Returns the recognised text. */
    suspend fun ocr(imageRef: String): String
    /**
     * Hands an approved draft to WhatsApp / email through Android's share screen. Android never lets an app send
     * a WhatsApp message silently, so "sent" means: opened in WhatsApp with text + attachment filled in.
     */
    suspend fun deliver(draft: Draft): Boolean
}

/** The AI layer. App: OkHttp client for POST {AI_ENDPOINT} with { task, input } (same protocol as the web /api/ai). */
interface AiPort {
    /** @throws AiUnavailable on timeout, network error, missing key, or { ok: false }. Returns `result`, and `model`. */
    suspend fun call(task: String, input: JsonElement, timeoutMs: Long): AiResponse
}

data class AiResponse(val result: JsonElement, val model: String)

class AiUnavailable(message: String) : Exception(message)

/** Persistence for runs and the idempotency ledger (checkpoints survive app restarts). App: JSON files. */
interface RunStore {
    fun save(run: Run)
    fun load(id: String): Run?
    fun all(): List<Run>
    fun ledgerContains(key: String): Boolean
    fun ledgerPut(key: String, output: Map<String, JsonElement>)
    fun ledgerGet(key: String): Map<String, JsonElement>?
}

// ───────────── Engine API (core implements; app consumes) ─────────────

data class CompileResult(
    val workflow: Workflow,
    val clarifications: List<Clarification>,
    val source: String,            // "gemini" | "device" (on-phone model + compiler) | "local"
    val reasoning: List<String>,
    val issues: List<ValidationIssue>,
    val model: String? = null,
    val taughtBy: String,          // "demonstration" | "voice" | "screen"
)

interface RunController {
    val runId: String
    val run: StateFlow<Run>
    fun approve(stepId: String)
    fun reject(stepId: String)
    fun answer(text: String)
    fun cancel()
    suspend fun await(): Run
}

interface KriyantaEngine {
    val actions: Map<String, ActionSpec>
    fun validate(workflow: Workflow): List<ValidationIssue>
    fun topoLevels(workflow: Workflow): List<List<String>>
    /** Step id → ids it depends on (depends_on ∪ {{refs}}), for drawing graph edges. */
    fun dependencies(workflow: Workflow): Map<String, Set<String>>
    suspend fun compileFromTrace(trace: DemoTrace, offline: Boolean = false): CompileResult
    suspend fun compileFromNarration(text: String, scenario: ScenarioId? = null, offline: Boolean = false): CompileResult
    fun applyClarification(workflow: Workflow, clarification: Clarification): Workflow
    /** Starts a run in the engine's scope. Progress is the controller's StateFlow and is checkpointed to RunStore. */
    fun startRun(workflow: Workflow, trigger: RunTrigger, offline: Boolean = false): RunController
    fun controller(runId: String): RunController?
    /** Continues a checkpointed, unfinished run after the process restarted (no side effect repeats). */
    fun resume(runId: String, workflow: Workflow): RunController?
}
