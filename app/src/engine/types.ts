/**
 * Kriyanta shared contract. Engine, AI layer and UI all build against this file.
 * Change it only by agreement: other modules depend on every name here.
 *
 * Pipeline: Teach (DemoTrace) → Understand + Generalize (VariableSpec[]) →
 * Compile (Workflow DSL) → Validate (ValidationIssue[]) → Execute (Run) → Verify.
 */

// ───────────────────────── 1. Demonstration (Teach mode) ─────────────────────────

/** Simulated apps inside the phone frame. The demonstration happens on these instrumented screens. */
export type PhoneAppId = 'chats' | 'catalog' | 'sheet' | 'invoice' | 'camera' | 'calendar';

export type DemoEventType =
  | 'open_app'          // user switched app
  | 'read_message'      // user opened a chat message (payload: message text)
  | 'select_text'       // user selected/copied a span of text in an app
  | 'lookup'            // user looked something up (e.g. catalog search)
  | 'fill_field'        // user typed / pasted into a field (sheet cell, invoice field)
  | 'compute'           // user used the calculator or typed a computed value
  | 'create_document'   // user generated an invoice / ID
  | 'compose_message'   // user wrote a reply
  | 'capture_photo'     // user took/uploaded a photo (receipt), OCR text attached
  | 'voice_note';       // user narration during teaching (speech-to-text)

export interface DemoEvent {
  seq: number;
  at: number;                 // epoch ms
  app: PhoneAppId;
  type: DemoEventType;
  target?: string;            // e.g. "sheet.column:Customer", "invoice.field:qty", "catalog.search"
  value?: string;             // the value involved, exactly as the user saw/typed it
  context?: string;           // surrounding text (e.g. full message), OCR text, narration
}

export interface DemoTrace {
  id: string;
  scenario: ScenarioId;
  startedAt: number;
  events: DemoEvent[];
  narration: string;          // concatenated voice notes (may be Hindi/English/Hinglish)
}

export type ScenarioId = 'orders' | 'expenses' | 'events';

// ───────────────────────── 2. Generalization ─────────────────────────

export type VariableKind =
  | 'input'       // changes every run, comes from the trigger (customer, product, qty)
  | 'constant'    // same every run (shop name)
  | 'lookup'      // fetched from a data source (unit price from catalog)
  | 'derived'     // computed from others (total = qty * price)
  | 'generated'   // produced fresh each run (invoice number)
  | 'template';   // text built from other variables (confirmation message)

export interface VariableSpec {
  name: string;                 // snake_case, e.g. "customer"
  kind: VariableKind;
  type: 'string' | 'integer' | 'number' | 'date' | 'email' | 'phone';
  demonstratedValue: string;    // what it was in the demo, e.g. "Rahul"
  source: string;               // human-readable origin, e.g. "order message", "catalog.lookup(product)"
  confidence: number;           // 0..1
  rationale: string;            // why the AI classified it this way (shown in AI Analysis screen)
}

/** A question the system asks instead of guessing (during compile or during a run). */
export interface Clarification {
  id: string;
  question: string;             // e.g. "Is ₹499 always the price, or should I look it up in the catalogue?"
  options?: string[];
  field?: string;               // variable or step input this resolves
  answer?: string;
}

// ───────────────────────── 3. Workflow DSL ─────────────────────────

/**
 * Values in step inputs are either literals or template strings referencing
 * earlier outputs: "{{trigger.message}}", "{{extract.customer}}", "{{const.shop_name}}".
 * A string that is exactly one reference keeps the referenced value's type.
 */
export type InputValue = string | number | boolean | null | InputValue[] | { [k: string]: InputValue };

export type TriggerType = 'shared_message' | 'photo' | 'manual';

export interface WorkflowTrigger {
  type: TriggerType;
  description: string;
}

export interface Step {
  id: string;                         // unique, snake_case; referenced as {{id.field}}
  action: ActionId;                   // must exist in the action registry
  title: string;                      // short human label for the graph node
  inputs: Record<string, InputValue>;
  depends_on: string[];               // explicit DAG edges (validator also infers edges from references)
  requires_approval?: boolean;        // pause before executing (mandatory for outward-facing actions)
  retry?: { max: number; backoff_ms: number };
}

export interface Workflow {
  id: string;
  name: string;
  version: number;
  scenario: ScenarioId;
  trigger: WorkflowTrigger;
  constants: Record<string, string | number>;   // referenced as {{const.name}}
  variables: VariableSpec[];
  steps: Step[];
  createdAt: number;
  sourceTraceId?: string;
}

// ───────────────────────── 4. Action registry (allowlist) ─────────────────────────

/** The ONLY operations a workflow may use. The AI cannot invent others. */
export type ActionId =
  | 'ai.extract'             // inputs: { text, schema: {field: type} }            → { ...fields, missing: string[] }
  | 'ocr.read'               // inputs: { image_ref }                                → { text }
  | 'validate.required'      // inputs: { fields: {name: value} }                    → { ok, missing: string[] }  (missing → clarification)
  | 'catalog.lookup'         // inputs: { product }                                  → { unit_price, sku, matched_name }
  | 'math.multiply'          // inputs: { a, b }                                     → { result }
  | 'math.add'               // inputs: { values: number[] }                         → { result }
  | 'text.classify'          // inputs: { text, labels: string[] }                   → { label }
  | 'id.generate'            // inputs: { prefix }                                   → { id }
  | 'sheet.find_duplicate'   // inputs: { sheet, column, value }                     → { exists, row? }
  | 'sheet.append_row'       // inputs: { sheet, row: {col: value} }                 → { row_number }      side effect
  | 'invoice.generate'       // inputs: { invoice_no, customer, items, total, shop } → { pdf_ref, invoice_no } side effect
  | 'message.prepare'        // inputs: { to, text, channel: 'whatsapp'|'email' }    → { draft_ref, text, link }
  | 'message.send'           // inputs: { draft_ref }                                → { sent: true }      side effect, approval REQUIRED
  | 'calendar.create_event'; // inputs: { title, date, attendee }                    → { event_ref }       side effect

export interface ActionSpec {
  id: ActionId;
  label: string;
  description: string;                                   // also fed to the AI compiler prompt
  inputs: Record<string, { type: string; required: boolean }>;
  outputs: Record<string, string>;
  sideEffect: boolean;                                   // writes outside the engine → idempotency key + approval rules
  mustApprove: boolean;                                  // validator rejects the workflow if requires_approval is not set
}

// ───────────────────────── 5. Validation ─────────────────────────

export interface ValidationIssue {
  severity: 'error' | 'warning';
  stepId?: string;
  code:
    | 'UNKNOWN_ACTION' | 'MISSING_INPUT' | 'BAD_REFERENCE' | 'CYCLE'
    | 'DUPLICATE_STEP_ID' | 'APPROVAL_REQUIRED' | 'TYPE_MISMATCH' | 'UNUSED_STEP';
  message: string;
}

// ───────────────────────── 6. Execution ─────────────────────────

export type RunState =
  | 'CREATED' | 'VALIDATED' | 'RUNNING' | 'WAITING_FOR_APPROVAL' | 'WAITING_FOR_INPUT'
  | 'COMPLETED' | 'FAILED' | 'RETRYING' | 'CANCELLED' | 'PARTIALLY_COMPLETED';

export type StepState = 'pending' | 'ready' | 'running' | 'waiting_approval' | 'waiting_input'
  | 'succeeded' | 'failed' | 'skipped' | 'retrying' | 'deduplicated';

export interface StepRun {
  stepId: string;
  state: StepState;
  resolvedInputs?: Record<string, unknown>;
  output?: Record<string, unknown>;
  error?: string;
  attempts: number;
  idempotencyKey?: string;      // sha-256 of workflowId+version+stepId+resolvedInputs, side-effect steps only
  startedAt?: number;
  finishedAt?: number;
}

export interface Run {
  id: string;
  workflowId: string;
  workflowVersion: number;
  state: RunState;
  trigger: { type: TriggerType; payload: string };   // e.g. the shared message text
  steps: Record<string, StepRun>;
  clarification?: Clarification;                     // set when state = WAITING_FOR_INPUT
  log: { at: number; level: 'info' | 'warn' | 'error'; stepId?: string; message: string }[];
  startedAt: number;
  finishedAt?: number;
}

// ───────────────────────── 7. Simulated world (phone apps' data) ─────────────────────────

export interface ChatMessage { id: string; from: string; text: string; at: number; phone?: string }
export interface CatalogItem { sku: string; name: string; aliases: string[]; unit_price: number }
export interface SheetRow { [column: string]: string | number }
export interface Sheet { name: string; columns: string[]; rows: SheetRow[] }
export interface Invoice { invoice_no: string; customer: string; items: { name: string; qty: number; unit_price: number }[]; total: number; shop: string; createdAt: number }
export interface Draft { id: string; to: string; channel: 'whatsapp' | 'email'; text: string; sent: boolean; link?: string }
export interface CalendarEvent { id: string; title: string; date: string; attendee: string }
