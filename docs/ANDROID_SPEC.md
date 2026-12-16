# Kriyanta for Android: build spec

The Round 1 web prototype (`app/`) proved the idea on simulated screens. The native Android app makes it **real**:

- A WhatsApp order arrives on the phone. Kriyanta reads the notification and runs the learned workflow.
- A heads-up notification says "Order from Priya Nair ready: ₹1,497 · INV-0002", with **Approve & send**.
- One tap opens WhatsApp with the confirmation typed and the PDF invoice attached.
- The row is already in a real Google Sheet.

You teach it by doing the task in the real apps while it records the screen (with consent), by saying it in Hinglish, or by watching a sample.

**Rules for every agent**
- **Nothing is pushed or deployed.** No `git push`, no `vercel`. Do not commit either; the orchestrator commits.
- Read `docs/SPEC.md` (web spec) and the web source in `app/src/` for behaviour. The web app is the reference implementation, and its tests are the behaviour spec.
- **Contract files** are owned by the orchestrator:
  - `android/core/src/main/kotlin/.../core/Model.kt` and `Ports.kt`
  - `android/app/src/main/java/.../AppGraph.kt`
  - `AndroidManifest.xml`, all `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`
  - Do not edit them. Request changes in `docs/ANDROID_CHANGES.md`, and only add new things, never rename. Work around them meanwhile.
- **Build:** run everything from `android/` with `./gradlew ...`. JDK 17 is configured in `gradle.properties`. Never add dependencies yourself: request them in ANDROID_CHANGES.md. Available now: Compose BOM 2024.10.01 (material3, icons-extended, animation), navigation-compose, lifecycle (runtime/viewmodel compose, service), kotlinx-serialization-json, coroutines, OkHttp 4.12, ML Kit text-recognition 16.0.1, play-services-auth 21.2.0, JUnit 4.
- **Don't break the build for others.** Before you finish a chunk of work, `./gradlew :core:test :app:assembleDebug` must pass. If another agent's half-finished file breaks it, tell the orchestrator; don't edit their file.

## Modules and ownership

| Agent | Owns |
|---|---|
| **Core** | `android/core/**` except `Model.kt` / `Ports.kt`. Pure Kotlin, no Android imports. |
| **App** (UI + data) | `app/.../ui/**`, `app/.../data/**`, `MainActivity.kt`, `KriyantaApp.kt` (wires AppGraph), `res/values/**` except strings that others request |
| **Integrations** | `app/.../integrations/**`: notification listener, approval/notifications, PlatformEffects (PDF, OCR, WhatsApp delivery), voice (SpeechRecognizer), CSV export |
| **Capture** | `app/.../capture/**` (screen-recording teach), `app/.../sheets/**` (Google Sheets mirror + sign-in), plus new server tasks in `app/api/_lib/gemini.ts` and `app/src/ai/protocol.ts` (web repo; **local only, never deployed**) |

Package root: `com.naanstop.kriyanta` (app) and `com.naanstop.kriyanta.core` (core).

## Core agent: port the engine to Kotlin

- Port these web files to Kotlin with the same behaviour:
  - `app/src/engine/` (registry, template, validate, schedule, execute, hash, fields)
  - `app/src/ai/` (local-extract, local-compiler, voice-compiler, compile, protocol building, fromGemini mapping)
  - `app/src/data/` (catalogue, sample traces, sample inputs)
- Expose `fun createEngine(world: WorldPort, effects: PlatformEffects, ai: AiPort?, store: RunStore, scope: CoroutineScope, clock: () -> Long = System::currentTimeMillis): KriyantaEngine`.
- **Pure connectors run in core:** ai.extract (via AiPort, then local fallback), validate.required, catalog.lookup, math.*, text.classify, id.generate, sheet.find_duplicate. **Side effects go through the ports:** sheet.append_row → `world.appendRow`, invoice.generate → `world.saveInvoice` + `effects.renderInvoicePdf`, message.prepare → `world.saveDraft` (WhatsApp link text), message.send → `effects.deliver` (approval required), ocr.read → `effects.ocr`, calendar.create_event → `world.addCalendarEvent`.
- When the message has no phone number, fill it from `world.phoneFor(sender)`.
- **Same AI protocol as the web:** `ai.call("compile" | "compile_narration" | "extract" | "classify" | ..., input)` with the same input JSON shapes (see `app/src/ai/protocol.ts`). Budget: 25 s for compile, with one repair round-trip if at least 6 s remain. Otherwise fall back to local, with a plain-language note ("Gemini took too long to answer, so the on-device compiler built this workflow instead").
- **`SCREEN_TEXT` events (new, from screen recording)** need a `compile_screen` AI task. The capture agent adds it server-side. The local fallback should still do something sensible: find values that appear in a WhatsApp frame and later in a sheet/invoice frame, and classify them as inputs. Coordinate the input JSON shape with the capture agent through ANDROID_CHANGES.md.
- **Port the web tests** (`app/src/engine/*.test.ts`, `app/src/ai/*.test.ts` except live Gemini) to JUnit with fake ports, including the full hero script. Priya → (Priya Nair, Black T-shirt, 3, 499, 1497); Arjun → asks, then 2 → 1798; re-run → deduplicated; injection → clarification, no side effects; voice sentences; expenses; events.
- **First ~20 minutes:** ship `createEngine` plus the full API surface (it may be stubbed) and `SampleData` (catalog, chats, SAMPLE_TRACES, SAMPLE_INPUTS). Then write "CORE API READY" in ANDROID_CHANGES.md, because the other agents compile against it.

## App agent: UI + data

- **data/:**
  - `FileWorld : WorldPort`: JSON in filesDir, seeded from core `SampleData`. After a local append it calls `AppGraph.sheetMirror?.append(...)`, and failures are logged, never fatal.
  - `FileRunStore : RunStore`.
  - `HttpAiPort : AiPort`: OkHttp, `BuildConfig.AI_ENDPOINT`, with timeouts.
  - `FileWorkflowRepository`, `DataStoreish SettingsRepository` (a JSON file is fine).
  - Everything exposes StateFlows so Compose updates live.
- **KriyantaApp.onCreate** wires AppGraph. It uses `integrations.AndroidEffects(context)` and `capture.AndroidScreenTeach(context)`. Until those exist, use temporary internal stubs in `data/` and swap them when the classes land.
- **Screens (Compose, Material 3).** Keep the web prototype's visual identity: navy `#0B1830`, signal yellow `#F5C518`, Devanagari kicker labels above English titles, railway "station board" route graph. Use the `impeccable` skill for design quality. Primary flow: **Teach → Review → Run**.
  1. **Onboarding (first launch):** what Kriyanta does in 3 cards, then permission steps, each with its "why": notifications (POST_NOTIFICATIONS), WhatsApp order watcher (opens the notification-access settings), microphone (voice), optional Google Sheet.
  2. **Home:** learned workflows (cards: name, version, runs, minutes saved; an "Auto on WhatsApp" switch per workflow), recent runs, a big "Teach a new task" button.
  3. **Teach:** three ways.
     - (a) **Do it in your apps**: screen recording via `AppGraph.screenTeach`. Consent, then a floating "Recording · Stop" notification while the user works in WhatsApp etc., then return.
     - (b) **Bas bolo / Just tell me**: voice via `integrations.VoiceInput`, with a live transcript and a typed fallback.
     - (c) **Watch a sample**: animated replay of `SAMPLE_TRACES`.
     - Every path ends in `engine.compileFromTrace` / `compileFromNarration`.
  4. **Understand:** streamed reasoning lines, the variables table (value → `{{name}}`, kind chip, confidence bar), clarification cards, a source badge (Gemini / on-device). For voice-taught workflows, the phrases are linked to their steps.
  5. **Workflow:** a route graph drawn with Compose Canvas, laid out with `topoLevels` and `dependencies`. Lock icon on approval steps, the validation checklist, a JSON view, versions with rollback.
  6. **Run:** a live graph with step states, the log, the values found, an approval sheet and a clarification sheet (in-app), the invoice PDF (open/share), and the draft.
  7. **Sheet:** the local Orders/Expenses/Participants tables, "Export CSV" (integrations helper), and Google Sheet connect status (capture agent's sheets UI entry point).
  8. **History**, and **Settings/Privacy**: offline compiler, the auto-trigger workflow choice, reset demo data, what is stored and where.
- **MainActivity** handles `ACTION_SEND`:
  - text → pick a workflow (or the auto one), then Run;
  - image → the expenses workflow with the image URI.
  - It also handles deep links from notifications (`kriyanta://run/<runId>`, extras).

## Integrations agent: the phone's real powers

- **`WhatsAppListenerService` (NotificationListenerService)** watches only `com.whatsapp` / `com.whatsapp.w4b`.
  - It parses sender (EXTRA_TITLE, minus " (2 messages)" and group prefixes) and text (EXTRA_TEXT / EXTRA_MESSAGES for MessagingStyle).
  - It ignores summaries, "x new messages", and media placeholders.
  - It de-duplicates repeated posts of the same message (WhatsApp re-posts on every update).
  - **Order detection:** if settings.autoTrigger and the text looks like an order (the core extractor finds a catalogue product or a quantity + product word), start `engine.startRun(workflow, RunTrigger(SHARED_MESSAGE, formatted payload "[date] Sender: text", source="whatsapp_notification"))`.
  - Remember the sender's phone if the notification exposes it (Person URI tel:).
- **Notifications:**
  - Channel "Orders" (high importance).
  - While a run is going: "Kriyanta is preparing Priya's order…"
  - On WAITING_FOR_APPROVAL: a heads-up "Ready: 3 × Black T-shirt · ₹1,497 · INV-0002 for Priya Nair", with actions **Approve & send** / **Review** / **Reject**.
  - On WAITING_FOR_INPUT: the question, answered **inline with RemoteInput** ("How many hoodies did Arjun order?" → type 2).
  - On completion: a summary.
  - `ApprovalReceiver` handles the actions through `AppGraph.engine.controller(runId)`. If the process died, it resumes from RunStore with `engine.resume`.
- **`AndroidEffects : PlatformEffects`:**
  - `renderInvoicePdf`: android.graphics.pdf.PdfDocument with a clean A5 invoice (shop, invoice no, date, customer, items table, total, "Generated by Kriyanta"), saved in filesDir/invoices.
  - `ocr`: ML Kit TextRecognition on a URI/path.
  - `deliver(draft)`: build an ACTION_SEND to `com.whatsapp` (or w4b) with the text and the PDF via FileProvider. Add the `jid` extra (`<digits>@s.whatsapp.net`) to jump to the contact's chat when the phone is known; otherwise use the chooser. Email drafts use ACTION_SENDTO mailto. It must be started from an Activity context or with FLAG_ACTIVITY_NEW_TASK. Android blocks background activity starts, so tapping Approve on the notification launches a trampoline through MainActivity (PendingIntent.getActivity), not a broadcast-then-startActivity.
- **`VoiceInput`:** a SpeechRecognizer wrapper (hi-IN / en-IN, partial results, `EXTRA_PREFER_OFFLINE` = true when available), exposed as a Flow of partial/final text and an RMS level for a waveform.
- **`CsvExport`:** a sheet becomes a CSV in filesDir/exports, shared via FileProvider (opens in Excel / Sheets).
- **Tests:** unit-test the notification parsing and order detection (pure functions; put them in a plain Kotlin file so they run as JVM unit tests).

## Capture agent: screen-recording teach + Google Sheets

- **`AndroidScreenTeach : ScreenTeach` + `ScreenCaptureService`** (foreground service, type mediaProjection, ongoing notification with a Stop action).
  - Use MediaProjection → VirtualDisplay → ImageReader (scaled to ~720p). Sample a frame every ~700 ms, but only when the screen changed (a cheap downscaled hash).
  - ML Kit OCR each kept frame. Drop the status bar and nav bar areas.
  - Find the foreground app if possible. Use UsageStatsManager only if granted; otherwise infer it from the OCR content: WhatsApp header/chat layout, the Sheets grid, a Kriyanta screen.
  - Produce `DemoEvent(type = SCREEN_TEXT, app = package or best guess, value = new text compared with the previous frame, context = full frame text)`. Collapse near-duplicate frames. Narration comes from VoiceInput.
  - Respect the Android 14+ rule: the consent intent each session, the foreground service started before `getMediaProjection`, and the projection callback registered.
  - Privacy: frames stay on the phone. Only OCR'd text goes to the compiler. Bitmaps are never written to disk. A clear red recording indicator.
- **Server task `compile_screen`, local only:**
  - Add it to `app/api/_lib/gemini.ts` and `app/src/ai/protocol.ts` (web repo).
  - Input: `{ frames: [{t, app, text, newText}], narration, actions, context }`. Output: the same CompileOutput.
  - Its prompt explains that this is OCR of someone doing the task in real apps: find the message that started it, the values copied into later screens, the lookups and calculations.
  - Do not deploy. The phone reaches it through `adb reverse tcp:5173 tcp:5173` with `npm run dev` in `app/`. Make sure the existing web tests still pass (`cd app && npx vitest run`).
- **Google Sheets mirror (`sheets/`):**
  - Sign-in with `Identity.getAuthorizationClient(context).authorize(...)`, scope `https://www.googleapis.com/auth/spreadsheets`.
  - Create a spreadsheet "Kriyanta – Sharma Fashion House" (Sheets REST v4 over OkHttp) with tabs Orders/Expenses/Participants and header rows, or let the user paste an existing sheet URL.
  - `GoogleSheetsMirror : SheetMirror` appends rows with `values:append` (USER_ENTERED). Tokens are refreshed through authorize() again (no refresh token handling needed).
  - **It needs a Google Cloud OAuth client (Android type) with package `com.naanstop.kriyanta` and the debug keystore SHA-1. The user must create it.** Write exact step-by-step instructions to `docs/GOOGLE_SHEETS_SETUP.md`, including the SHA-1 (get it with keytool from `~/.android/debug.keystore`; the password is `android`). Build so that "not configured" fails gracefully with a clear message in the UI.
  - Expose a small Compose entry point for the App agent: `sheets.GoogleSheetCard()` (connect / connected to <title> / open in Sheets / disconnect).

## Demo script (Round 2): this must work on a real phone

1. Install. Onboarding grants notification access, notifications and the mic.
2. Teach by **doing it in WhatsApp**: record → open the WhatsApp chat with Rahul's order → open the Kriyanta sheet/invoice (or Google Sheets) and fill it → stop. The analysis and the graph appear. (Fallbacks: voice teach, sample teach.)
3. Turn on "Auto on WhatsApp" for the workflow, and connect a Google Sheet.
4. A teammate sends a WhatsApp message: "3 black tshirt bhej dijiye. Priya Nair". Within seconds a heads-up notification shows "Ready: ₹1,497 · INV-0002". Approve & send opens WhatsApp in Priya's chat with the text and the PDF attached. The Google Sheet has the new row.
5. Arjun: "need some hoodies asap". The notification asks "How many hoodies?" The user replies inline with "2", and it completes.
6. The same message again: no duplicate. An injection message: treated as data.
7. Share a receipt photo to Kriyanta: ML Kit OCR → an expense row.

## Verification (every agent)

- `./gradlew :core:test :app:assembleDebug` is green.
- The emulator `Pixel_10_Pro` exists (`$LOCALAPPDATA/Android/Sdk/emulator/emulator -avd Pixel_10_Pro -no-snapshot-save`, adb in `platform-tools`).
  - The user's real phone will be connected later; check `adb devices` and prefer the real device if it is present.
  - Install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
  - Drive with `adb shell input` / `am start`. Simulate WhatsApp notifications on the emulator with a small debug-only "post fake WhatsApp notification" helper. The listener can't see other apps' fake notifications, so give the listener's parsing a debug entry point instead.
  - Screenshot with `adb exec-out screencap -p > file.png` and LOOK at the screenshots.
- Only one agent should drive the emulator at a time. Use `docs/ANDROID_CHANGES.md` to announce "EMULATOR: <agent> using until <time>", and release it when done.
