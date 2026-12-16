package com.naanstop.kriyanta.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/*
 * Kriyanta shared contract (Kotlin). Mirrors app/src/engine/types.ts of the web prototype.
 * Engine (core), app UI, integrations and capture all build against this file.
 * Change it only additively, and log every change in docs/ANDROID_CHANGES.md.
 *
 * Pipeline: Teach (DemoTrace) → Understand + Generalize (VariableSpec) → Compile (Workflow)
 *           → Validate (ValidationIssue) → Execute (Run) → Verify.
 */

// ───────────── 1. Demonstration ─────────────

@Serializable
enum class ScenarioId { @SerialName("orders") ORDERS, @SerialName("expenses") EXPENSES, @SerialName("events") EVENTS }

@Serializable
enum class DemoEventType {
    @SerialName("open_app") OPEN_APP,
    @SerialName("read_message") READ_MESSAGE,
    @SerialName("select_text") SELECT_TEXT,
    @SerialName("lookup") LOOKUP,
    @SerialName("fill_field") FILL_FIELD,
    @SerialName("compute") COMPUTE,
    @SerialName("create_document") CREATE_DOCUMENT,
    @SerialName("compose_message") COMPOSE_MESSAGE,
    @SerialName("capture_photo") CAPTURE_PHOTO,
    @SerialName("voice_note") VOICE_NOTE,
    /** Android only: OCR text of one screen-recording frame while teaching in real apps. app = package name. */
    @SerialName("screen_text") SCREEN_TEXT,
}

@Serializable
data class DemoEvent(
    val seq: Int,
    val at: Long,
    /** Web: 'chats' | 'catalog' | 'sheet' | ... ; Android screen capture: the foreground package, e.g. "com.whatsapp". */
    val app: String,
    val type: DemoEventType,
    val target: String? = null,
    val value: String? = null,
    val context: String? = null,
)

@Serializable
data class DemoTrace(
    val id: String,
    val scenario: ScenarioId,
    val startedAt: Long,
    val events: List<DemoEvent>,
    val narration: String = "",
)

// ───────────── 2. Generalization ─────────────

@Serializable
enum class VariableKind {
    @SerialName("input") INPUT, @SerialName("constant") CONSTANT, @SerialName("lookup") LOOKUP,
    @SerialName("derived") DERIVED, @SerialName("generated") GENERATED, @SerialName("template") TEMPLATE,
}

@Serializable
data class VariableSpec(
    val name: String,
    val kind: VariableKind,
    val type: String,                 // string | integer | number | date | email | phone
    val demonstratedValue: String,
    val source: String,
    val confidence: Double,
    val rationale: String,
)

@Serializable
data class Clarification(
    val id: String,
    val question: String,
    val options: List<String> = emptyList(),
    val field: String? = null,
    val answer: String? = null,
)

// ───────────── 3. Workflow DSL ─────────────

@Serializable
enum class TriggerType { @SerialName("shared_message") SHARED_MESSAGE, @SerialName("photo") PHOTO, @SerialName("manual") MANUAL }

@Serializable
data class WorkflowTrigger(val type: TriggerType, val description: String)

@Serializable
data class RetryPolicy(val max: Int, @SerialName("backoff_ms") val backoffMs: Long)

/** Inputs are JSON literals or "{{step.field}}" / "{{trigger.message}}" / "{{const.name}}" template strings. */
@Serializable
data class Step(
    val id: String,
    val action: String,                       // must be an ActionId in the registry
    val title: String,
    val inputs: Map<String, JsonElement> = emptyMap(),
    @SerialName("depends_on") val dependsOn: List<String> = emptyList(),
    @SerialName("requires_approval") val requiresApproval: Boolean = false,
    val retry: RetryPolicy? = null,
)

@Serializable
data class Workflow(
    val id: String,
    val name: String,
    val version: Int,
    val scenario: ScenarioId,
    val trigger: WorkflowTrigger,
    val constants: Map<String, JsonPrimitive> = emptyMap(),
    val variables: List<VariableSpec> = emptyList(),
    val steps: List<Step>,
    val createdAt: Long,
    val sourceTraceId: String? = null,
)

// ───────────── 4. Action registry (allowlist) ─────────────

/** The ONLY operations a workflow may use. Same ids and semantics as the web prototype. */
object ActionId {
    const val AI_EXTRACT = "ai.extract"
    const val OCR_READ = "ocr.read"
    const val VALIDATE_REQUIRED = "validate.required"
    const val CATALOG_LOOKUP = "catalog.lookup"
    const val MATH_MULTIPLY = "math.multiply"
    const val MATH_ADD = "math.add"
    const val TEXT_CLASSIFY = "text.classify"
    const val ID_GENERATE = "id.generate"
    const val SHEET_FIND_DUPLICATE = "sheet.find_duplicate"
    const val SHEET_APPEND_ROW = "sheet.append_row"
    const val INVOICE_GENERATE = "invoice.generate"
    const val MESSAGE_PREPARE = "message.prepare"
    const val MESSAGE_SEND = "message.send"
    const val CALENDAR_CREATE_EVENT = "calendar.create_event"
    const val STOCK_CHECK = "stock.check"
    const val STOCK_DEDUCT = "stock.deduct"
}

@Serializable
data class InputSpec(val type: String, val required: Boolean)

@Serializable
data class ActionSpec(
    val id: String,
    val label: String,
    val description: String,
    val inputs: Map<String, InputSpec>,
    val outputs: Map<String, String>,
    val sideEffect: Boolean,
    val mustApprove: Boolean,
)

// ───────────── 5. Validation ─────────────

@Serializable
data class ValidationIssue(
    val severity: String,     // "error" | "warning"
    val stepId: String? = null,
    val code: String,         // UNKNOWN_ACTION | MISSING_INPUT | BAD_REFERENCE | CYCLE | DUPLICATE_STEP_ID | APPROVAL_REQUIRED | TYPE_MISMATCH | UNUSED_STEP
    val message: String,
)

// ───────────── 6. Execution ─────────────

@Serializable
enum class RunState {
    CREATED, VALIDATED, RUNNING, WAITING_FOR_APPROVAL, WAITING_FOR_INPUT,
    COMPLETED, FAILED, RETRYING, CANCELLED, PARTIALLY_COMPLETED,
}

@Serializable
enum class StepState {
    @SerialName("pending") PENDING, @SerialName("ready") READY, @SerialName("running") RUNNING,
    @SerialName("waiting_approval") WAITING_APPROVAL, @SerialName("waiting_input") WAITING_INPUT,
    @SerialName("succeeded") SUCCEEDED, @SerialName("failed") FAILED, @SerialName("skipped") SKIPPED,
    @SerialName("retrying") RETRYING, @SerialName("deduplicated") DEDUPLICATED,
}

@Serializable
data class StepRun(
    val stepId: String,
    val state: StepState,
    val resolvedInputs: Map<String, JsonElement>? = null,
    val output: Map<String, JsonElement>? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val idempotencyKey: String? = null,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
)

@Serializable
data class RunTrigger(val type: TriggerType, val payload: String, val source: String = "manual") // source: manual | share | whatsapp_notification

@Serializable
data class LogEntry(val at: Long, val level: String, val stepId: String? = null, val message: String)

@Serializable
data class Run(
    val id: String,
    val workflowId: String,
    val workflowVersion: Int,
    val state: RunState,
    val trigger: RunTrigger,
    val steps: Map<String, StepRun>,
    val clarification: Clarification? = null,
    val log: List<LogEntry> = emptyList(),
    val startedAt: Long,
    val finishedAt: Long? = null,
)

// ───────────── 7. The world the connectors act on ─────────────

@Serializable
data class ChatMessage(val id: String, val from: String, val text: String, val at: Long, val phone: String? = null)

@Serializable
data class CatalogItem(
    val sku: String,
    val name: String,
    val aliases: List<String>,
    @SerialName("unit_price") val unitPrice: Double,
    /** Units in stock; null = not tracked (orders for it are never held back). */
    val stock: Int? = null,
)

@Serializable
data class Sheet(val name: String, val columns: List<String>, val rows: List<Map<String, JsonPrimitive>>)

@Serializable
data class InvoiceItem(val name: String, val qty: Double, @SerialName("unit_price") val unitPrice: Double)

@Serializable
data class Invoice(val invoiceNo: String, val customer: String, val items: List<InvoiceItem>, val total: Double, val shop: String, val createdAt: Long, val pdfPath: String? = null)

@Serializable
data class Draft(val id: String, val to: String, val channel: String, val text: String, val sent: Boolean = false, val attachmentPath: String? = null, val runId: String? = null)

@Serializable
data class CalendarEvent(val id: String, val title: String, val date: String, val attendee: String)
