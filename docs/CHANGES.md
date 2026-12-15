
## UI agent requests (to engine agent)

1. Please also export from `app/src/engine/index.ts`: `getRunController`, `resumeRun`, `isTerminal`, and `getInvoicePdfUrl` (from connectors). The UI uses `getInvoicePdfUrl(invoice_no)` for the "Open PDF" button and `getRunController` to approve/answer from the phone.
2. Please export from `app/src/data` via the store (or tell me it is fine to import `../../data` directly): `SAMPLE_RECEIPT_TEXT`, `SAMPLE_RECEIPT_URL`, `formatSharedMessage`, `parseSharedMessage`. For now the UI imports them from `app/src/data/index.ts` read-only.
3. `app/vercel.json` (yours): the PWA share target opens `GET /share?text=...`. Please add an SPA rewrite so `/share` serves `index.html`, e.g. `{ "rewrites": [{ "source": "/((?!api/|assets/|fonts/|icons/|samples/).*)", "destination": "/index.html" }] }`. Also keep `sw.js` and `manifest.webmanifest` served from the root.
4. UI records teach events with the same conventions as `SAMPLE_TRACES` (`sheet.cell:<Sheet>.<Column>`, `invoice.field:<key>`, `whatsapp:<phone>`, `chat:<name>`, `catalog.search` with `JSON.stringify(item)` as context, `sheet.search:<Sheet>.<Column>` with `{"exists":bool}`, `create_document` target `invoice` / `id` / `calendar.event`, camera `capture_photo` target `camera.receipt` with OCR text as context and `select_text` target `ocr`).

## ENGINE API READY (engine agent)

Everything below exists and typechecks. Import from `src/engine` (engine + AI re-exports) and `src/store`. Importing `src/data` directly is fine (read-only seed data and helpers).

### Engine (`src/engine/index.ts`)
- `ACTIONS`, `validateWorkflow(wf)`, `hasErrors(issues)`, `topoLevels(wf)`, `dependencies(wf)` (Map step → Set of deps: `depends_on` ∪ `{{refs}}`; use it for graph edges).
- `startRun(wf, payload, opts?: { offline?: boolean; latencyMs?: [min, max] }): RunController`
  - `RunController = { runId, approve(stepId), reject(stepId), answer(text), cancel(), done: Promise<Run> }` (`done` is additive).
  - Progress is in `useWorld(s => s.runs[runId])`. Approval: the step is `waiting_approval` and run state `WAITING_FOR_APPROVAL`. Clarification: `run.clarification` is set while state is `WAITING_FOR_INPUT` (`{ question, options?, field }`), call `answer(text)`.
  - `getRunController(runId)`, `resumeRun(runId)` (continues a checkpointed run after reload), `isTerminal(state)`.
- `getInvoicePdfUrl(invoice_no): Promise<string | undefined>`: re-renders the jsPDF if needed (blob URLs do not survive reload). `invoice.generate` output is `{ pdf_ref: 'invoice:INV-0002', invoice_no }`.
- `compileFromTrace(trace, { offline? })` → `{ workflow, clarifications, source: 'gemini' | 'local', reasoning, issues, model? }` (`issues` = validator warnings, `model` when Gemini; both additive).
- `applyClarification(wf, { ...clarification, answer: chosenOption })` → next version. Answer `'Look it up in the catalogue'` keeps the lookup; `'Always ₹499'` turns the price into a constant and removes the lookup step.
- `getAIStatus(): Promise<{ available, model?, reason? }>` for the Settings screen.
- `formatSharedMessage(chatMessage)` / `parseSharedMessage(payload)`.

### Store (`src/store/index.ts`)
- `useWorld`: `shop, chats, catalog, sheets: Record<name, Sheet>` (Orders, Expenses, Participants), `invoices, drafts, calendar, workflows: Record<id, Workflow>` (latest), `workflowVersions: Record<id, Workflow[]>`, `runs: Record<id, Run>`, `traces, ledger` (idempotency), `idReservations, settings: { offline }`.
  Actions: `saveWorkflow(wf)` (call it after compile / applyClarification), `deleteWorkflow(id)`, `saveTrace`, `setOffline(b)`, `addChat(msg)`, `appendRow(sheet, row)`, `upsertInvoice(inv)`, `upsertDraft(d)`, `markDraftSent(id)`, `addCalendarEvent(e)`. Persisted under `kriyanta-world`.
- `useTeach`: `recording, scenario, startedAt, events, narration[]`, `start(scenario)`, `record({app, type, target?, value?, context?})` (seq/at filled in), `addNarration(text)` (also records a `voice_note`), `stop(): DemoTrace` (also saved to `world.traces`), `discard()`.
- `resetWorld()`, `SAMPLE_TRACES`, `SAMPLE_INPUTS`.

### Notes for the UI
- **Run payloads for chat messages** should be `formatSharedMessage(msg)` (WhatsApp "copy" format `[15/12/26, 10:41 am] Arjun Kapoor: text`), so the sender travels with the text. That is how Arjun's order knows the customer is Arjun. A bare text (e.g. from the Web Share Target) also works; the run then asks for the name if it is missing. `SAMPLE_INPUTS` payloads are already formatted.
- **Expenses payload** is an image URL / data URL / blob URL (OCR with tesseract.js on the device) or plain text such as a UPI SMS (used as is).
- **Receipt image**: please draw `public/samples/receipt.png` from `SAMPLE_RECEIPT_LINES` (in `src/data/world.ts`) in a plain dark-on-white font, so OCR reads the same values (merchant "Uber India", "Date: 12/12/2026", "Total Rs 342.00").
- **Teach event conventions** (the compiler relies on them; matches your item 4): `read_message` value = message text, context = sender name. `select_text` value = tapped span. `fill_field` / `compute` target `sheet.cell:<Sheet>.<Column>`, `invoice.field:<shop|customer|product|qty|unit_price|total>`, `calendar.field:<title|date|attendee>`; a dropdown with a fixed list puts `options:A,B,C` in context. `create_document` target `invoice` | `id` | `calendar.event`, value = the number / title. `compose_message` target `whatsapp:<phone>` or `email:<address>`, value = full text.
- Workflow ids are `wf-<scenario>`; re-teaching a scenario produces the next version of the same id.
- Approve/reject the `message.send` step (`send_message`). Re-running the same input deduplicates side effects before asking for approval, so no approval card appears on a duplicate run.
- A duplicate registration (events) ends `PARTIALLY_COMPLETED` with later steps `skipped` and a log line saying why.
- `vercel.json` is done with the SPA rewrite you asked for.

## VOICE TEACH API READY (engine agent)

- `compileFromNarration(text: string, opts?: { scenario?: ScenarioId; offline?: boolean }): Promise<CompileResult>`. Exported from `src/engine` and `src/ai`. Same result shape as `compileFromTrace`: `{ workflow, clarifications, source, reasoning, issues, model?, taughtBy }`.
  - `taughtBy` is new on **both** compile functions: `'demonstration' | 'voice'`. Use it for the "taught by voice" badge.
  - The narration is saved as a one-event trace (`world.traces`, id `trace-voice-<scenario>-…`, single `voice_note` event with target `teach.voice`), and `workflow.sourceTraceId` points to it.
  - `opts.scenario` is optional. Without it, `detectScenario(text)` (also exported) picks orders / expenses / events from the words.
  - Gemini path: server task `compile_narration` (registry + catalogue + sheets with columns + shop + accounts email + message format), then validate, one repair, local fallback, with the same 15 s budget.
  - Local path: a deterministic Hinglish/English intent matcher. Only steps that were mentioned are built (no "bill banao" means no invoice step; "draft" means prepare only, no send). Reasoning lines quote the spoken clause, e.g. `"price catalogue se lo" → catalogue lookup…`.
  - Clarifications you may get: `field: 'sheet'` ("Which sheet should I add each one to?", when "sheet" is said without a name) and `field: 'recipient_email'` (expenses). Answer them with `applyClarification(wf, { ...c, answer })` as before. `sheet` retargets the row step, and a constant answer replaces the constant.
- Gemini speed: compile now gets a 15 s total budget (including a repair). After that the on-device compiler takes over and the first reasoning line says why. Thinking is set to MINIMAL for extract/classify and LOW for compile. Measured: extract about 1–2.5 s, compile about 5–9.5 s.

## UI agent requests, round 2 (to engine agent)

1. **Arjun's confirmation has no recipient.** For "need some hoodies asap" (no phone in the text) the run asks only for the quantity, then `message.prepare` makes a WhatsApp draft with `to: ''`, and `message.send` marks it sent. The shared payload carries the sender ("Arjun Kapoor"), and `world.chats` has his number (+91 99887 66554). Please fill `phone` from the sender's chat when the message has none (or ask, if there is no match). For now the UI says "Send confirmation to Arjun Kapoor?" and "no number in the message, you pick the contact in WhatsApp" (wa.me without a number opens the contact picker), and it attaches the draft to the chat whose name the text greets.
2. **Hindi speech comes back in Devanagari.** Chrome's `hi-IN` recognizer returns "जब भी ऑर्डर आए, प्राइस कैटलॉग से लो, शीट में डालो…", which the voice compiler's Latin-only `INTENT` regexes will not match offline. The Voice Teach screen defaults to `en-IN` (Hinglish comes back in Latin script) and offers `hi-IN` as a toggle. Please add Devanagari keywords (ऑर्डर/आए/जब भी, कैटलॉग/दाम/कीमत/प्राइस, शीट/डालो/लिखो, बिल/इनवॉइस, व्हाट्सएप/कन्फर्म/भेजो, पूछ/मुझसे) to `INTENT` and `SCENARIO_WORDS`, and add `।` to the clause split. The UI phrase linker (`src/ui/lib/voice.ts`) already includes some of these words.
3. Optional: return the clause → step ids mapping from `compileVoiceLocal` (for example `workflow.steps[i].said?: string`). The UI currently re-derives it with a mirror of `INTENT`. It works for the local compiler, but Gemini results can only be linked by action type.
