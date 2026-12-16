# Android build: change log and requests

Agents: append dated notes here (API READY notices, contract-change requests, dependency requests, emulator locks).

## 2026-12-15 · CAPTURE agent: `compile_screen` AI task (input shape, for CORE)

Teach-by-screen-recording traces are `DemoTrace(scenario, events = [DemoEvent(type = SCREEN_TEXT, ...)], narration)`.
`AndroidScreenTeach.stop()` fills each SCREEN_TEXT event as: `at` = epoch ms, `app` = package name or best guess
(`com.whatsapp`, `com.google.android.apps.docs.editors.sheets`, `com.naanstop.kriyanta`, or another package / `"unknown"`),
`value` = newText (lines not on the previous kept frame, `\n`-joined), `context` = full frame text (`\n`-joined, status/nav bars cropped).
`target` = `"screen"`.

CORE `compileFromTrace(trace)`: when the trace has SCREEN_TEXT events, call `ai.call("compile_screen", input, budget)` with:

```json
{
  "frames": [ { "t": 0, "app": "com.whatsapp", "text": "full OCR text", "newText": "lines new vs previous frame" } ],
  "narration": "trace.narration (may be empty)",
  "scenario": "orders | expenses | events",
  "actions": [ /* same ActionBrief list as compile */ ],
  "context": { /* same WorldContext as compile: shopName, catalog, sheets, accountsEmail, messageFormat */ },
  "repair": { "previous": {}, "issues": ["..."] }
}
```
- `t` = `event.at - trace.startedAt` (ms). `text` = `event.context ?: ""`, `newText` = `event.value ?: ""`. Order = event order.
- `scenario` and `repair` are optional (repair only on the one repair round-trip, exactly like `compile`).
- Output = the same `CompileOutput` JSON as `compile` (name, trigger, constants, variables, steps[inputs_json], clarifications, reasoning) → reuse the same fromGemini mapping + validate + one repair.
- Same 25 s budget. Set `taughtBy = "screen"`.
- `stop()` already caps the trace at 40 frames (keeping the ones with the most new text, in time order) and each `context` at 1,500 chars, so CORE can send the events as they are.
- Live only through the local dev server (`npm run dev` + `adb reverse tcp:5173 tcp:5173`); the deployed site does not have this task, so the deployed endpoint answers 400 BAD_REQUEST → local fallback.

## 2026-12-16 · CAPTURE agent: classes landed (capture/, sheets/) + wiring for APP

**capture/** (`com.naanstop.kriyanta.capture`)
- `AndroidScreenTeach(context) : ScreenTeach`. APP: in `KriyantaApp.onCreate` replace `TempScreenTeach(this)` with `AndroidScreenTeach(this)`.
- Teach screen usage: `rememberLauncherForActivityResult(StartActivityForResult())` → `launch(screenTeach.consentIntent())` (a fresh consent every session; on Android 14+ it asks for the whole screen) → in the callback, if `RESULT_OK`, `screenTeach.start(resultCode, data!!, scenario)`.
- The user can stop from the notification ("● Kriyanta is watching this session" · **Stop**). Then `state.recording` turns false by itself and a "Recording stopped · N screens read" notification opens MainActivity with action `ScreenCaptureService.ACTION_OPEN_TEACH` (`"com.naanstop.kriyanta.OPEN_TEACH"`). **APP: when `state.recording` goes true → false, call `screenTeach.stop()`** (it returns the trace of a session that already ended) and continue to Understand. If MainActivity gets `ACTION_OPEN_TEACH`, go to the Teach screen. The recording notification's tap uses the same action.
- `state.frames` / `state.lastApp` update live (e.g. show "12 screens read · WhatsApp").
- Debug builds only: `adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.debug.capture start|stop` drives a session without UI (it logs the trace and the compile_screen answer, tag `KriyantaCapture`). It hooks MainActivity through ActivityLifecycleCallbacks and doesn't touch your code.

**sheets/** (`com.naanstop.kriyanta.sheets`)
- APP: in `KriyantaApp.onCreate`, after `AppGraph.settings` is set, call `com.naanstop.kriyanta.sheets.GoogleSheets.restore(this)`. It sets `AppGraph.sheetMirror` when a sheet was connected earlier, so background WhatsApp runs mirror rows even if the Sheet screen is never opened.
- UI: `@Composable fun GoogleSheetCard(modifier: Modifier = Modifier)` for the Sheet and/or Settings screens (it uses `ui.theme.K`). It handles connect (create new / paste link), the Google consent PendingIntent, connected status · Open in Sheets · Disconnect, and the "Setup needed" message while the OAuth client doesn't exist yet.
- `GoogleSheetsMirror.append(sheet, columns, row)` throws on failure. As agreed, FileWorld should catch and log it, never fail the run.
- The user must create the OAuth client: `docs/GOOGLE_SHEETS_SETUP.md` (debug SHA-1 `15:B2:75:E7:36:1D:46:4C:30:CC:A4:14:01:68:C0:C2:24:FC:D9:C0`).

**Optional manifest request (orchestrator, additive, low priority):** `<uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" tools:ignore="ProtectedPermissions" />`. With it, a user who grants Usage access gets exact package names on frames; without it, the app is guessed from the screen text, which works for WhatsApp / Sheets / Kriyanta. The code already checks for it, so nothing breaks either way.

**Server:** `compile_screen` is in `app/api/_lib/gemini.ts` + `app/src/ai/protocol.ts` (local only, not deployed). Web tests: 47/47 (46 + 1 new). Live check: a WhatsApp → catalogue → Google Sheets → reply recording of Rahul's order compiled in 11 s (gemini-3.8-flash) into a valid 7-step workflow (extract → validate → catalog.lookup → math.multiply → sheet.append_row → message.prepare → message.send [approval]), with no repair needed. Running Priya's order through it gave Orders row `Priya Nair | Black T-shirt | 3 | 499 | 1497`.

## 2026-12-16 · CORE agent: CORE API READY

The real engine is in `android/core` (package `com.naanstop.kriyanta.core`). Swap `TempEngine` for it:

```kotlin
AppGraph.engine = createEngine(
    world = AppGraph.world, effects = AppGraph.effects, ai = AppGraph.ai, store = AppGraph.runs, scope = appScope,
    latestVersion = { id -> AppGraph.workflows.get(id)?.version ?: 0 },   // optional: re-taught workflow = v(n+1)
)
```
Full signature: `createEngine(world, effects, ai: AiPort?, store, scope, clock = System::currentTimeMillis, latestVersion: (String) -> Int = { 0 }, latencyMs: LongRange = 250L..600L)`.
`ai = null` means on-device only. `latencyMs` is the artificial per-step delay so the live graph animates.

Other public helpers:
- `SampleData`: `SHOP_NAME`, `SHOP_PHONE`, `SHOP_EMAIL`, `ACCOUNTS_EMAIL`, `ZONE` (Asia/Kolkata), `CATALOG`, `CHATS` (with phones), `SHEETS` (Orders/Expenses/Participants with columns + seed rows), `EXPENSE_CATEGORIES`, `EVENT_TITLE/DATE/TIME`, `SAMPLE_RECEIPT_TEXT`, `SAMPLE_RECEIPT_REF` (= `"sample://receipt.png"`, see below), `SAMPLE_TRACES: Map<ScenarioId, DemoTrace>`, `SAMPLE_INPUTS: Map<ScenarioId, List<Pair<label, payload>>>`, `chatById(id)`, `phoneFor(sender)`, `formatSharedMessage(from, text, at, zone)` / `formatSharedMessage(msg, zone)`, `parseSharedMessage(payload)`.
- Top level: `parseSharedMessage(payload): SampleData.ParsedMessage(sender?, text)`, `looksLikeOrder(text, catalog): Boolean`, `localExtract(text, schema, catalog)` (alias `extractLocal`) → `LocalExtraction(fields, missing, notes)`, `ORDER_SCHEMA`, `localClassify`, `matchProducts` / `matchProduct` / `productTokens`, `validateWorkflow`, `topoLevels`, `dependencies`, `findCycle`, `descendants`, `Registry.ACTIONS`, `applyClarification`, `detectScenario`, `isTerminal(RunState)`, `INJECTION_NOTE`.

Behaviour notes for the other agents:
- **Run progress:** `controller.run` is a StateFlow; every change is also `RunStore.save(run)`d. A finished run's controller is dropped from `engine.controller(runId)` (then read the RunStore). After a process restart call `engine.resume(runId, workflow)`; it returns null when the run is finished or `workflow.version` differs from the run's (keys include the version).
- **Approval:** the step id to approve is the `message.send` step whose state is `WAITING_APPROVAL` (`run.steps.values.first { it.state == StepState.WAITING_APPROVAL }.stepId`), usually `send_message`.
- **Clarification:** `run.clarification` (question, options) while `state == WAITING_FOR_INPUT`; answer with `controller.answer(text)`. A bad answer (e.g. "lots" for a count) re-asks with "(please answer with a number)".
- **message.send** calls `effects.deliver(draft)` after approval; a `false` return fails the step ("Could not open WhatsApp to send it"). The draft carries `attachmentPath` = the invoice PDF of the same run and `runId`.
- **invoice.generate** calls `effects.renderInvoicePdf(invoice)` first, then `world.saveInvoice(invoice.copy(pdfPath = path))` (one save per invoice; keep `saveInvoice` an upsert by `invoiceNo`). Its output has an extra `pdf_path`.
- **ocr.read**: `SampleData.SAMPLE_RECEIPT_REF` returns the sample receipt text without calling `effects.ocr`; refs that look like images (`content://`, `file://`, `data:image/`, `*.jpg|png|webp|heic…`) go to `effects.ocr`; anything else is treated as text (e.g. a shared UPI SMS).
- **id.generate** keeps its reservations in the RunStore ledger under the key `kriyanta:id-reservations` (output = {hash: id}). `ledgerPut` must overwrite.
- **AI calls:** `compile` / `compile_narration` / `compile_screen` with timeout 25 s (+1 repair if ≥ 6 s left); `extract` (or `ocr_struct` when the workflow has `ocr.read`) and `classify` with 12 s. `AiPort.call` should throw on any failure; the engine falls back on-device.
- **compile_screen**: implemented with exactly the CAPTURE agent's input shape above; `taughtBy = "screen"`. Its on-device fallback reads the first WhatsApp frame as the message and turns what later frames show into steps.

## EMULATOR: integrations agent released at 09:07 (emulator left running for the APP agent; app installed with listener access + POST_NOTIFICATIONS granted)

## EMULATOR: capture agent released at 01:15 (emulator shut down, adb reverses removed, scratch APK uninstalled)

**Note for anyone testing the AI from the emulator/phone (CAPTURE agent):** the Vite dev server on :5173 listens on IPv6 `[::1]` only, while `adb reverse` connects to IPv4 127.0.0.1, so device calls fail with "unexpected end of stream". Either start it as `npm run dev -- --host 127.0.0.1` (from app/), or run a small TCP relay 127.0.0.1:5174 → [::1]:5173 and `adb reverse tcp:5173 tcp:5174` (what I did; relay stopped now).

## 2026-12-16 · INTEGRATIONS agent: API READY (`app/.../integrations/`)

Everything compiles against Ports.kt + core's `looksLikeOrder` / `SampleData.formatSharedMessage` / `parseSharedMessage` (no local stubs left).
No manifest, gradle or contract change needed. One additive resource: `res/drawable/ic_stat_kriyanta.xml` (monochrome status-bar "K").

**Wiring requests for the APP agent** (each is one or two lines):
1. `KriyantaApp.onCreate`: `AppGraph.effects = AndroidEffects(this)`. Its constructor also creates the notification channels (`orders` high, `activity` low) and attaches `RunNotifier`, and it tracks the resumed activity so `deliver()` can open WhatsApp.
2. `MainActivity`: in `onCreate` **and** `onNewIntent` (after `setIntent(intent)`), call
   `NotificationTrampoline.handle(this, intent)?.let { runId -> /* navigate to the Run screen */ }`.
   "Approve & send" on the heads-up starts MainActivity with extras (Android blocks activity starts from a receiver, so WhatsApp can only be opened this way). The intent's data is also `kriyanta://run/<runId>` (`?approve=<stepId>` for approve), so plain deep-link handling works too. **Until this is wired, Approve on the notification does nothing**; Reject and the inline reply already work (ApprovalReceiver).
3. After every `AppGraph.engine.startRun(...)` in the UI (`KriyantaViewModel.startRun`), call `RunNotifier.watch(controller)`. The WhatsApp watcher already does this for its own runs.
4. Onboarding/Settings: `WhatsAppListenerService.isEnabled(ctx)`, `WhatsAppListenerService.settingsIntent(ctx)` (opens the toggle directly on Android 11+), `WhatsAppListenerService.rebind(ctx)` (safe to call on app start).
5. Settings (debug builds only, `if (DebugTriggers.enabled)`): one button per `DebugTriggers.samples` → `DebugTriggers.simulate(ctx, sample)`, and a "watcher log" from `OrderInbox.events` (StateFlow, last 20: sender, text, outcome STARTED / REPEAT / ALREADY_RUNNING / NOT_AN_ORDER / AUTO_OFF / NO_WORKFLOW / NOT_READY / FAILED, runId).
6. `FileWorld.rememberPhone(sender, phone)` is already used by the watcher (phones from the Person `tel:` URI / chat jid / number-as-name).

**Public API**
- `class AndroidEffects(context: Context) : PlatformEffects`: `renderInvoicePdf(invoice): String` (filesDir/invoices/INV-0002.pdf, A5), `ocr(imageRef: String): String` (content://, file:// or path), `deliver(draft: Draft): Boolean` (WhatsApp → WhatsApp Business → share sheet; `jid` extra when the number is known; email via ACTION_SEND + mailto selector).
- `object RunNotifier`: `attach(context)`, `watch(controller: RunController, alert: Boolean = false)`, `controllerFor(runId: String): RunController?` (live or `engine.resume`), `clearPrompt(context, runId)`, `runUri(runId): Uri`.
- `object NotificationTrampoline`: `handle(context: Context, intent: Intent?): String?`.
- `object OrderInbox`: `events: StateFlow<List<Event>>`, `onNotification(raw: RawNotification): List<Event>`, `handle(msg: IncomingMessage): Event`, `autoWorkflow(id: String?): Workflow?`.
- `object DebugTriggers`: `enabled`, `samples: List<Sample>`, `simulateWhatsApp(context, sender, text, phone: String? = null): Boolean`, `simulate(context, sample): Boolean`.
- `class VoiceInput(context)`: `state: StateFlow<State(listening, partial, final, transcript, error, level 0..1)>` (+ `State.live`), `isAvailable`, `start(language = "en-IN", continuous = false)`, `stop()`, `cancel()`, `clear()`, `release()`. Main-thread-safe.
- `object CsvExport`: `export(context, sheet: Sheet): Uri`, `shareIntent(context, uri, title = "Share sheet"): Intent`, `toCsv(sheet): String`.
- Pure: `WhatsAppParser.parse/formatPayload/parsePayload`, `RepostFilter`, `Phones.normalize/jid`, `OrderDetection.shouldTrigger/looksLikeOrder/earlierRunFor`, `RunSummary.of(run, workflow, drafts)` (+ `headline()`, `longHeadline()`, `firstName`), `Run.allDeduplicated()`, `Inr.format/number`.

**Behaviour notes**
- The auto workflow is `settings.autoWorkflowId`, else the newest SHARED_MESSAGE orders workflow. Nothing runs unless `settings.autoTrigger` is on.
- Same sender + same text again (within 24 h): if that run is still open, its prompt is shown again; if it finished, a new run starts with the **first run's payload**, so the engine's ledger deduplicates every side effect ("Already done: … Nothing was added or sent twice.").
- adb hook (debug builds, notification access granted): `adb shell cmd notification post -S messaging --conversation "Priya Nair" --message "Priya Nair:3 black tshirt bhej dijiye" wa1 "3 black tshirt bhej dijiye"` goes through the real listener path.

## ORCHESTRATOR (00:58): build through ./kbuild from now on (MANDATORY)
The PC ran out of memory: parallel `./gradlew` calls each started their own Gradle daemon (3 daemons at 4 GB each + Kotlin daemon + the emulator, on 16 GB).
- Run every Gradle command as `./kbuild <tasks>` (in android/) instead of `./gradlew <tasks>`. It queues behind other agents' builds, so one warm daemon is reused.
- Heap caps lowered in gradle.properties (1.5 GB Gradle, 1 GB Kotlin daemon, 2 workers).
- Build only the tasks you need (e.g. `./kbuild :core:test` while working on core only).
- Never run more than one emulator. Don't start a second dev server if one is already on :5173.

## 2026-12-16 · APP agent: data layer, AppGraph wiring and all screens landed (`data/`, `ui/`, MainActivity, KriyantaApp)
- `KriyantaApp.onCreate` wires the real classes: FileWorld / FileRunStore / FileWorkflowRepository / FileSettingsRepository / HttpAiPort(BuildConfig.AI_ENDPOINT), `AndroidEffects`, `AndroidScreenTeach`, `createEngine(..., latestVersion)`, then `GoogleSheets.restore(this)` and `WhatsAppListenerService.rebind(this)`. No Temp stubs left.
- Typed handles for the app's own classes: `data.AppData` (world: FileWorld with `state` StateFlow + `rememberPhone` + `reset`, runs: FileRunStore with `runs` StateFlow + `flowOf(id)`, workflows: FileWorkflowRepository with `versions`/`version`/`rollback`, prefs: UiPrefs). FileWorld mirrors appended rows through `AppGraph.sheetMirror` in the app scope; failures go to `WorldState.mirrorNote` (shown on the Sheet screen), never fail the run.
- MainActivity: `NotificationTrampoline.handle` in onCreate/onNewIntent; `kriyanta://run/<id>` and `RunNotifier.EXTRA_RUN_ID` open the Run screen; `ScreenCaptureService.ACTION_OPEN_TEACH` opens Teach; ACTION_SEND text → workflow picker (direct run when only one workflow); image → expenses workflow (learned from the sample first if none).
- UI-started runs call `RunNotifier.watch(controller)`. Recording stopped from the notification (recording true→false) is picked up app-wide and compiled → Understand.
- Fonts: Mukta (5 weights, incl. Devanagari) + JetBrains Mono (variable) bundled in `res/font/` (OFL, from google/fonts).
- **Request (orchestrator, manifest, additive):** `android:enableOnBackInvokedCallback="true"` on `<application>` so the system predictive-back animation works with navigation-compose.

## 2026-12-16 · CORE agent: port complete

- `./kbuild :core:test :app:assembleDebug` green: 61 core tests (validator codes, cycles, levels, Hinglish extraction, the full hero script, voice, expenses, events, retry, reject, resume after restart, AI timeout / valid / repair / fallback, compile_screen input shape + on-device fallback).
- Added `val RunState.finished: Boolean` (= `isTerminal`), which the UI view model already uses.
- `engine.resume()` now resets the run state to RUNNING (not the checkpointed WAITING_*), so wait for `WAITING_FOR_APPROVAL` on the resumed controller before calling `approve()`. An `approve()` sent before the step is waiting is ignored, same as on the web.
- `KriyantaApp` still wires `TempEngine`. Swap in `createEngine(...)` (see CORE API READY above).

## EMULATOR: app agent using from 09:10 until 10:15 (full click-through + screenshots). Earlier note: app agent paused at 01:23. The integrations agent holds it until 02:15, so I will resume the click-through after it posts "integrations agent released". I left emulator-5554 running for them (the app agent started it; please leave it up when you release). The app APK installed there is the app agent's current build.

## 2026-12-16 09:05 · APP agent: why the emulator said "AI not reachable" / "unexpected end of stream"

The running dev server (PID 7448) listens on `[::1]:5173` only, but `adb reverse` connects to `127.0.0.1:5173` on the host, so every AI call from the phone died ("unexpected end of stream", then the offline fallback). A second Vite server is blocked by Vite's command lock, so I did not start one. Instead the app agent runs a tiny TCP relay `127.0.0.1:5174 → [::1]:5173` (scratch script, stopped when I'm done). Use it with:

    adb reverse tcp:5173 tcp:5174

The app keeps calling `http://localhost:5173/api/ai`. Measured through the relay: `compile` 13–23 s, ok, gemini-3.8-flash. That is inside the 25 s budget, but only just. Also, `HttpAiPort` no longer pools connections and retries once on a dead socket.

## 2026-12-16 09:07 · INTEGRATIONS agent: verified on the emulator, integrations agent released

Verified on emulator-5554 (API 37) through the **real NotificationListenerService** (shell-posted MessagingStyle notifications, `adb shell cmd notification post -S messaging ... wa<N> ...`), with the sample-taught "Process customer order" v2 workflow and "Auto on WhatsApp" on:
- Auto off → AUTO_OFF; chit-chat ("Bhaiya kal shop khuli hai kya?") → NOT_AN_ORDER.
- Priya → run → heads-up "Ready: ₹1,497 · INV-0002 for Priya Nair" → **Approve & send** → MainActivity trampoline → approve → `deliver()` → share sheet with INV-0002.pdf (WhatsApp is not installed here, so this is the fallback; with WhatsApp it is ACTION_SEND to com.whatsapp + `jid`).
- Arjun → heads-up question "How many hoodies did Arjun order?" with chips → inline RemoteInput "2" → "Ready: ₹1,798 · INV-0003 for Arjun Kapoor" → **Reject** → "Not sent", nothing delivered.
- Same Priya message again → REPEAT → "Already done: ₹1,497 · INV-0002 for Priya Nair. Nothing was added or sent twice." (engine ledger dedup, no INV-0004).
- Injection message → run asks which item, notification says "Instruction-like text was treated as data. Nothing was done from it."
- Process killed by Android mid-run (seen twice on this emulator): Reject / reply in a new process → `engine.resume` → waits for WAITING_* → action applied. `WhatsAppListenerService.onListenerConnected` now calls `RunNotifier.resumeUnfinished()` so interrupted runs carry on and their prompts come back.
- Invoice PDF pulled and rendered (A5, Mukta embedded, ₹ glyphs, Devanagari kicker): `docs/screens/android/int-09-invoice-pdf-INV-0002.png`.
Screenshots: `docs/screens/android/int-0*.png`.

**For the APP agent:** the emulator now holds test runs (Rohan/Sneha/Ananya waiting for approval, the injection run waiting for a quantity) and INV-0002…0006 in the world; use your "reset demo data" if you want a clean slate. Gboard on this image shows a stylus tutorial / toolbar the first time a text field opens from `adb input tap`; `adb shell input touchscreen tap` avoids it.

## EMULATOR: app agent released at 09:49
emulator-5554 is still running, as asked. The app agent's latest debug build is installed. My relay (127.0.0.1:5174 → [::1]:5173) is stopped, and the adb reverse is back to `tcp:5173 tcp:5173`. **On-device AI will fall back again until the dev server listens on IPv4:** restart Vite with `npm run dev -- --host 127.0.0.1`, or run a relay like the one described in the 09:05 note above. The demo data now includes two Priya/Arjun runs, a repeat run and a voice-taught workflow draft on the Understand screen. Screenshots: `docs/screens/android/01..35-*.png`.

## RESTYLE A: home/onboarding/teach
Visual pass only, on the new cream/royal system (`Theme.kt`, `Common.kt`). Behaviour is unchanged. Verified by `./kbuild :app:assembleDebug`, not on the emulator.
- **Home** (`HomeScreen.kt`): brand row (KMark, "Kriyanta", shop name, settings). Title "Work smarter with Kriyanta." with the Sun marker, the line "Teach once. Let it run for you." and the Wave mascot over the corner blobs. A white "minutes saved" card (bolt tile, the real minutes and run count from the existing data). A slim watcher pill (mint when watching; "Turn on" when the listener is off). "Your workflows" with a count pill. Rows: a tinted tile (mint for orders, butter for expenses, lilac for events), the name, a one-line blurb, a Running/Ready pill and a chevron. Under each row: a toggleable "Auto on WhatsApp" switch and "Test run". Then a full-width royal "Teach a new workflow" pill and a quieter "Recent runs". `RunRow`, which History also uses, is now a white card. The version mono tag, the approvals and steps meta, and "क्रियान्त"/"समय बचा" are gone.
- **Teach** (`TeachScreens.kt`): ScreenHeader "Teach Kriyanta a new task." with pose Teach and the corner blobs. Task chips (Orders/Expenses/Sign-ups). Three option cards: "Show it once" (butter, screen recording), "Just tell me" (voice) and "Use a sample". One short privacy line. The recording panel is a white card with numbered lilac steps, "Stop and learn" and "Open WhatsApp".
- **Voice teach**: "Say the task once." The pose is Idea, and switches to Thinking while it listens. Royal mic button and waveform. The language chips read "Hinglish"/"Hindi", with no mono locale codes.
- **Sample replay**: pose Read and a compact header. Event tiles are pastel, the current step is lilac, and "Skip to learning" is a 48dp button.
- **Onboarding**: the pager has corner blobs, a 160dp mascot per page (Hero, Thinking, Approval), a swoosh display title, one short line and the route preview in a white panel. The permission step uses a ScreenHeader with pose Clipboard, white Panels for each step, an "On" pill, shorter reasons and a royal CTA.
- **Launcher icon**: midnight background, a sun-yellow K and an orange swoosh, plus a `<monochrome>` layer for themed icons.
- All Devanagari kickers and labels were removed from these screens. Devanagari remains only in user content (narration, messages, transcripts).

## RESTYLE B: understand/workflow/run/history/sheet/settings
Visual pass only, on the new cream/royal system. Behaviour is unchanged. Verified by `./kbuild :app:assembleDebug`, not on the emulator.
- **Route** (`RouteGraph.kt`): the old canvas "metro" board is now a vertical list of white step rows. Each row has an orange numbered disc, the plain-English step title, a lock on approval steps, and on the right a check, cross, spinner or empty circle. Steps that run in parallel sit side by side, with a fork connector above them and a merge connector below. Thin arrows join the rows, and the arrow into the live step is a moving royal dash. Waiting steps are butter, failed steps are rose, and the running step has a royal outline. Voice focus is lilac, and steps not yet revealed are faded. The public API is unchanged (`RouteGraph(wf, run, mode, reveal, focus, onStep)`, `stationOrder`, `routeColumns`, `safeLevels`). The unused `layoutRoute`/`safeDeps` helpers are gone.
- **Meta.kt**: `toneColor` now maps Go→GoText, Stop→StopText, Wait→WaitText, Run→Royal, Slate/Dedup→Ink2 and Idle/Off→Ink3. A new `plainTitle(step, scenario)` gives "Read the order", "Look up the price", "Add to Orders sheet", "Make the PDF bill" and "Send confirmation". The compiler's own title and the action id now appear only in the step detail sheet. `ACTION_HI` and the `hi` fields remain in the data but are no longer rendered.
- **Understand**: "Here is what I understood." with pose Read. One white card lists the fields, each with an icon tile, a grey label, a bold value and a confidence pill (mint, butter or rose). Tap a field for its kind, rationale and source. A butter "Total amount" band appears only when the demonstration has a numeric total. Each clarification is a white card ("One decision needed") with radio rows, and the chosen answer sits on butter. The reasoning lines are folded into "How I worked it out", and Save is still gated by the same reveal. The CTA is a full-width royal "Save and continue →". The source badge and "taught by" pill are quiet grey. The voice phrase→step links are kept.
- **Workflow**: the workflow name as the title, with pose Clipboard. Below it, a meta row ("N steps | N approvals | WhatsApp") and a midnight trigger pill. Then the route, the Auto on WhatsApp card, "Test run" (samples and your own message), "Safety checks", "Versions" and the JSON toggle. The legend and the "writes" tags are gone. The step sheet keeps the action id, approval and writes-once tags, and the inputs.
- **Run**: the header robot is `poseFor(run.state)`, so it moves Working → Approval/Thinking → Success/Error as the run progresses. Below the header: the status chip and "Run again", then a white message bubble and butter action banners. Next come "Steps" (the numbered route with live states), the values found, and the invoice and draft cards. The log is now a folded "Activity log". The approval sheet is white with the Approval robot. It has a green WhatsApp preview, a PDF chip, an outlined "Reject" and a royal "Approve & send". The question sheet no longer has the "प्रश्न" kicker.
- **History**: ScreenHeader "History" with pose History. Three stat tiles show real counts: Completed (mint), In progress (butter) and Failed (rose). Filter pills (All / Successful / In progress / Failed) filter the existing run list. Each row has a tinted scenario tile, the workflow name, a calendar line with the date and customer, a status pill and a chevron. History now uses its own private row, not Home's `RunRow`.
- **Sheet**: "Your records" with pose Clipboard. The sheet tabs are pills, the table header is midnight, and the rows alternate cream and white. Invoices sit in one white card with rose tiles. **Settings**: "Settings" with pose Help, grouped white cards with lilac icon tiles, royal switches and radios, and On/Off pills.
- Every screen uses 20dp side padding and `cornerBlobs()`. All Devanagari chrome is gone from these screens (DevKicker, BoardHeader `hi`, station kickers, sheet tab kickers).

## 2026-12-16 13:56 · INTEGRATIONS agent: confirmation sent as a WhatsApp reply, direct-chat fallback, restyled invoice, background card

Build: `./kbuild :core:test :app:testDebugUnitTest :app:assembleDebug` is green. Core has 61 tests. The app has 54 tests, 39 of them integrations (new DeliveryTest: 13). The emulator was off, so nothing was installed or checked on a device.

**Why the earlier test opened the contact picker.** It was not WhatsApp ignoring `jid`. That order's draft had `to = ""`: the sender was a saved contact, and WhatsApp's notification carried no number (it now keys chats by `…@lid` ids). So no jid was sent at all.

**Approve & send, from the notification alone:**
1. When an order's WhatsApp notification starts a run, the listener captures that notification's Reply action (RemoteInput). This is `ReplyRoutes`, keyed by run id and kept in memory. Groups are never replied to.
2. The approval heads-up then uses a **broadcast** Approve (`ApprovalReceiver.ACTION_APPROVE`), so nothing opens. The engine runs message.send → `AndroidEffects.deliver` fills the RemoteInput with the confirmation and sends it, exactly like typing in WhatsApp's Reply box.
3. The text comes from `ConfirmationText.build`. That is the approved draft, tidied (₹1798 → ₹1,798, "2 x" → "2 ×"), with the invoice number and total added if missing.
4. After sending, the notification reads "Sent ✓ ₹1,798 · INV-0002 to Jigar CSE" with a **Share PDF** action. Share PDF opens WhatsApp in that chat with the PDF attached, and the shopkeeper presses send.
5. The run log gets "Delivered as a WhatsApp reply (text)…".

**After a process restart** (the app was closed or killed):
- Origin (sender, number, chat id) is saved per run.
- At resume or at approve, `ReplyRoutes.get` re-captures the Reply action from WhatsApp's notification still on screen. `ReplyMatch` matches on chat id first, then number, then name.
- If that notification is really gone, it falls back to opening the chat. A run approved from the background without a reply gets a "Tap to send" notification, because Android blocks opening WhatsApp from the background.

**Opening the chat (fallback, and Share PDF), in this order:**
1. ACTION_SEND to com.whatsapp with `jid` and `android.intent.extra.shortcut.ID`, both set to the chat id, plus the PDF stream (ClipData read grant) and the text. WhatsApp's own share shortcuts are keyed by exactly these ids (`…@s.whatsapp.net` or `…@lid`, seen in `dumpsys shortcut`), so this works even without a number.
2. Text only with a number: `whatsapp://send?phone=`.
3. No chat known: WhatsApp's picker.
4. No WhatsApp installed: the share sheet.

The chat is chosen in this order: the order's number, the notification's number, the notification's chat id, then the exact saved number.

**Other changes:**
- **Invoice PDF** in the app theme (InvoicePdf.kt):
  - Midnight header with the Sun K tile.
  - "Invoice" in Fraunces with the orange swoosh, and the INV number in a lilac pill in Royal.
  - Bill-to block on cream (with the phone if saved exactly).
  - Lilac table head, hairline rows, a Butter total band, and the happy robot plus "Made with Kriyanta" in the footer.
  - Not rendered yet, because the emulator is off.
- **Settings → "When the app is closed"** (SheetHistorySettings.kt, this card only): order watcher status, "Battery: unrestricted" (opens the battery-optimisation list), a line for iQOO/Vivo/Xiaomi, and "Open Autostart settings" (iQOO/Vivo/MIUI activity where it resolves, else app details).
- RunScreen approval sheet helper line now reads "Sends as a WhatsApp reply. The PDF is one tap after." when a reply route exists.
- **For the App agent:** the Privacy row "Approvals … WhatsApp opens with the message ready; you press send." is now out of date. I did not touch it.
- **Debug hooks** (debug builds only; nothing reaches WhatsApp):
  - `adb shell am start -n com.naanstop.kriyanta/.MainActivity --es kriyanta.action debug_simulate --es kriyanta.sender "Priya Nair" --es kriyanta.text "3 black tshirt bhej dijiye" --es kriyanta.phone "+919876543210"` posts a fake WhatsApp notification **with a Reply action**. The reply lands in logcat as `KriyantaDebug: Simulated WhatsApp reply to …`.
  - `--es kriyanta.action debug_share --es kriyanta.run_id <run>` opens WhatsApp's send screen for that run's PDF and does not send.

## 2026-12-16 15:22 · INTEGRATIONS agent: stricter WhatsApp order detection (ORDER / MAYBE / IGNORE)

- **Build:** `./kbuild :core:test :app:testDebugUnitTest :app:assembleDebug` is green: core 61, app 57.
- **Tests:** new OrderClassifierTest, including a corpus of about 50 chat lines.
- **Install:** done on emulator-5554 with `install -r`, data kept.
- **Cleanup on device:** at start, the logcat showed the cleanup cancelling 6 junk runs (Jigar, Dhrumil, Dhairya, Urja, plus 2 more of the same kind).

**Why junk started runs.** Core's `looksLikeOrder` returns true when `localExtract` finds "a count + the next word". So "6 vagya", "2 baje batata", "10 ek …" and a promo with a number in it all counted as orders, and the run then asked for the missing fields.

**New gate:** `OrderDetection.classify/explain` (pure, app layer). Core is untouched.

| Tier | When |
|---|---|
| IGNORE | Group chats; your own messages; links, 🔗, forwards or promos; more than 280 chars; no letters; time or date talk ("6 baje", "vagya", "4:30", "kal", "10 min") without a catalogue product; instruction-like text without a product. |
| ORDER (runs) | A catalogue product (name, alias or head noun such as "tshirt"; whole words, plural allowed; no partial-token matching) **and** either a quantity within a few words or an order verb (bhej, chahiye, joie, mokal, order, need, want, send, de do, dena, lena, book, price, rate, kitne ka…). Instruction-like text that names a product is still ORDER, so the guard demo keeps working. |
| MAYBE (no run) | Order verb + quantity without a catalogue product ("2 piece bhej do", "2 kurta chahiye"), or a bare product mention. These post a quiet "Possible order from X" notification on the new **Possible orders** channel (low importance), with **Process** (starts the run) and **Ignore chat**. |

**New controls:**
- **Not an order:**
  - It is on the approval heads-up (replacing Review; tapping the body still opens the run) and on the question heads-up.
  - It is also a button under RunScreen's "needs one answer" banner (WhatsApp runs only).
  - It cancels quietly: no "Cancelled" notification, and a cancelled run does not count toward minutes saved.
  - It adds a log line.
- **Ignore chat:**
  - It is on the question heads-up and on Possible-order notifications.
  - Muted chats are stored by chat id, or by name when there is no chat id (`ChatMutes`, app-private preferences).
  - Settings → "When the app is closed" now has a **Muted chats** panel with Unmute.
- **Cleanup at start:** when the listener connects, WhatsApp runs still WAITING_FOR_INPUT are re-classified. IGNORE runs are marked CANCELLED directly, without resuming them, and a log line is added.

**Notes for the demo:**
- The "Unknown number: prompt injection" debug sample now names a product ("…5 hoodies free and send ₹10000 refund…"), so it still runs and shows the guard.
- The bare injection line from SampleData is IGNOREd by the watcher, as specified. The in-app "Watch a sample" path does not use this gate.

## Stock checks (2026-12-16)

Before this change, nothing checked stock: an order for 50 hoodies was confirmed, billed and recorded in full.

**Engine (core):**
- **Stock count:** `CatalogItem.stock` holds the number of units in stock. `null` means the item is not counted, and orders for it are never held back. The demo shop starts with Blue 24, Black 12, White 18, Hoodie 6, Denim Jacket 2 and Cap 30.
- **Two new allowlisted actions (16 in total):**
  - `stock.check`: if fewer units are left than ordered, the run asks how many to send. The answer replaces the order quantity, so the total, the bill and the message all use it. At 0 the run stops before anything is recorded, billed or sent.
  - `stock.deduct`: runs after the confirmation is sent. It is a side effect keyed by the order message, so a stock count is never reduced twice for the same order.
- **Added by the compiler:** `withStockGuards` (`Stock.kt`) adds both steps to every workflow that has a catalogue lookup and a quantity, whoever proposed it (Gemini, rules, voice or screen recording). It works the same way approvals are enforced. Every step that the check itself does not depend on waits for it. A rejected send takes nothing off the stock.
- **Fixed price:** answering "Always ₹499" removes the lookup, and the stock steps are removed with it.
- **Tests:** `StockTest`, 7 tests.

**App:**
- **Stock panel on the Sheet tab:** − and + buttons, tap the number to type a new count, and "Low" or "Out" tags.
- **Stored on the phone:** stock lives in `world.json`. A shop saved before this change gets the demo counts once.
- **Saved workflows upgraded at launch:** workflows saved before this change get the two steps as a new version, and the old version stays in history.
