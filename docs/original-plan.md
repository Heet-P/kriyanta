# FlowForge — AI-Powered Automation by Demonstration

**Tagline:** Do it once. Never do it manually again.

**Track:** Productivity | **Platform:** Android-first

## 1. Product vision

FlowForge eliminates the need to manually program automations. Users demonstrate a task, AI understands its purpose, and a workflow compiler converts it into a reusable, validated program. A deterministic execution engine runs the approved program against supported applications.

```text
Teach → Observe → Understand → Generalize → Compile → Review → Execute → Verify
```

Unlike coordinate-based macro recorders, FlowForge learns semantic actions and dynamic variables. Unlike unrestricted AI agents, it executes only supported, validated operations.

## 2. Primary use case: small business order processing

A seller receives an order, extracts customer details, looks up prices, calculates totals, updates a spreadsheet, generates an invoice and prepares a confirmation. At 30 orders per day and four minutes per order, this consumes two hours daily.

First demonstration: Rahul orders two blue T-shirts at ₹499 each. FlowForge learns the process rather than memorizing Rahul or the quantity. A new order from Priya for three black T-shirts should trigger the same workflow with new values and a catalogue price lookup.

```text
Shared order message
  → Extract customer, product and quantity
  → Validate fields
  → Look up catalogue price
  → Calculate total
  → Append spreadsheet record
  → Generate invoice
  → Prepare confirmation
  → Request approval before sending
```

## 3. Core engines

| Engine | Responsibility |
|---|---|
| Observation | Collect authorized screenshots, shared content and supported integration events |
| Semantic understanding | Infer the purpose of demonstrated actions |
| Generalization | Identify constants, variables, calculations and external lookups |
| Compiler | Translate intent into a structured workflow DSL |
| Execution | Schedule and run validated actions |
| Verification | Check outputs, detect errors and prevent duplicate effects |

### Observation

Use Android MediaProjection for consent-based screen capture, ML Kit OCR for text extraction, share intents for explicit inputs, and optionally NotificationListenerService and UsageStatsManager for permitted context. Voice explanations can supplement ambiguous observations. Capture selected frames and changes rather than uploading entire recordings unnecessarily.

Android does not expose arbitrary cross-app clicks, copied values or application state through these APIs. Structured events must come from supported integrations or instrumented demonstration screens. Do not base the product on unrestricted Accessibility API control; Google Play restricts autonomous planning and execution through that API.

### Semantic understanding

A multimodal model maps observations to semantic operations, such as transferring a customer name from a message to a spreadsheet field. Provide the model with an allowlisted action registry and require structured output.

### Generalization

| Demonstrated value | Interpretation |
|---|---|
| Rahul | Dynamic customer variable |
| Blue T-shirt | Dynamic product variable |
| 2 | Dynamic quantity |
| ₹499 | Catalogue lookup or confirmed constant |
| ₹998 | Derived total |
| Business name | Constant |
| Invoice number | Generated identifier |
| Confirmation text | Template |

Multiple demonstrations help distinguish constants from variables. Two examples cannot establish a universal pricing rule; ask targeted clarification questions when necessary. This is interactive program synthesis, not merely replaying clicks.

## 4. Workflow compiler and DSL

Use a typed JSON domain-specific language. Never execute arbitrary AI-generated shell commands or Python code.

```json
{
  "name": "Process Customer Order",
  "version": 1,
  "trigger": {"type": "shared_message"},
  "steps": [
    {"id": "extract", "action": "ai.extract", "input": "{{trigger.message}}", "schema": {"customer": "string", "product": "string", "quantity": "integer"}},
    {"id": "price", "action": "catalog.lookup", "product": "{{extract.product}}", "depends_on": ["extract"]},
    {"id": "total", "action": "math.multiply", "inputs": ["{{extract.quantity}}", "{{price.unit_price}}"], "depends_on": ["price"]},
    {"id": "record", "action": "sheets.append_row", "data": {"customer": "{{extract.customer}}", "product": "{{extract.product}}", "quantity": "{{extract.quantity}}", "total": "{{total.result}}"}, "depends_on": ["total"]},
    {"id": "invoice", "action": "pdf.generate_invoice", "depends_on": ["record"]},
    {"id": "confirmation", "action": "message.prepare", "requires_approval": true, "depends_on": ["invoice"]}
  ]
}
```

This is an illustrative DSL; production action schemas must define all required inputs and outputs. Validate types, references, dependencies, permissions and required approvals before execution. Store versioned workflows for editing and rollback.

## 5. Execution engine

Represent workflows as directed acyclic graphs (DAGs). Use topological sorting, cycle detection, queues, state machines, hashing, parallel scheduling and exponential backoff. Persist checkpoints and use idempotency keys to prevent duplicate records during retries. External side effects cannot always be rolled back; support reconciliation and explicit compensating actions where possible.

States: CREATED, VALIDATED, RUNNING, WAITING_FOR_APPROVAL, COMPLETED, FAILED, RETRYING, CANCELLED, PARTIALLY_COMPLETED.

## 6. Architecture

```text
Android application
  Teach mode / Share receiver / Review / Dashboard / Approval
                    ↓ HTTPS
FastAPI gateway — Authentication and validation
                    ↓
AI layer — OCR / Vision / Intent / Generalization / Compilation
                    ↓ JSON DSL
Workflow engine — Validator / DAG scheduler / Variable resolver
                  Permissions / Execution / Verification
             ↙                         ↘
Database                          Connector registry
Users, workflows, versions,       Sheets, Gmail, Calendar,
observations, execution logs      PDF generation, Android intents
```

## 7. Technology stack

| Component | Recommended technology |
|---|---|
| Mobile | Kotlin, Jetpack Compose, Android Studio |
| Capture | MediaProjection, Android share intents |
| OCR | Google ML Kit |
| AI | Gemini or OpenAI multimodal model with structured outputs |
| Backend | Python, FastAPI |
| Validation | Pydantic |
| Graph processing | NetworkX |
| Database | PostgreSQL / Supabase |
| Local storage | Room |
| Authentication | Firebase Auth |
| Integrations | REST APIs, OAuth 2.0 |
| PDF generation | ReportLab |
| Deployment | Docker |
| Collaboration | Git |

Native Kotlin is preferred because teaching and capture rely heavily on Android APIs. No additional hardware is required beyond a smartphone and development computers.

### Documentation

- [Android MediaProjection](https://developer.android.com/media/grow/media-projection)
- [Android intents](https://developer.android.com/guide/components/intents-filters)
- [Google Play Accessibility API policy](https://support.google.com/googleplay/android-developer/answer/10964491)
- [ML Kit OCR](https://developers.google.com/ml-kit/vision/text-recognition/v2)
- [FastAPI](https://fastapi.tiangolo.com/)
- [NetworkX](https://networkx.org/)
- [Google Sheets API](https://developers.google.com/workspace/sheets/api)
- [Gmail API](https://developers.google.com/workspace/gmail/api)

## 8. MVP scope

Essential: teach mode, screenshot capture, share receiver, AI workflow generation, variable detection, JSON compiler, visual workflow review, execution engine, Sheets integration, PDF generation, email drafts, approval checkpoints and execution history.

Desirable: conditional branching, multiple demonstrations, notification triggers and voice-assisted teaching.

Out of scope: universal app control, arbitrary code execution, autonomous payments and a workflow marketplace.

## 9. Future capabilities

- Self-healing workflows: detect renamed fields and propose approved repairs.
- Workflow discovery: identify repeated patterns in explicitly authorized supported activities.
- Optimization: replace unnecessary UI steps with direct API operations.
- Composition: combine reusable sub-workflows into larger programs.
- Versioning: compare and restore previous workflow definitions.

## 10. Mobile screens

Home dashboard; Teach; Demonstration Review with sensitive-content removal; AI Analysis with uncertainties; visual Workflow Builder; Test Run; Approval Centre; Execution History; Connections; Privacy Settings.

The primary interaction should remain **Teach → Review → Run**.

## 11. Demonstration scenarios

| Scenario | Workflow |
|---|---|
| Business orders | Shared message → extraction → catalogue → total → spreadsheet → invoice → confirmation draft |
| Expenses | Receipt photo → OCR → classification → expense sheet → reimbursement draft |
| Event management | Registration → extraction → duplicate check → participant database → ID → confirmation draft → calendar entry |

All three should use the same compiler and execution engine, not separate hardcoded pipelines. Event management also offers an opportunity to test with university clubs.

## 12. Differentiation

Traditional macros record actions; workflow tools such as Zapier and n8n generally use configured integrations and workflow definitions; AI agents infer intent but may execute dynamically. FlowForge combines smartphone-native teaching, programming by demonstration, semantic generalization and deterministic execution. These individual concepts are not new. Their integration is the proposed contribution, not a verified claim of market uniqueness.

## 13. Security and privacy

| Risk | Mitigation |
|---|---|
| Sensitive screenshots | Local filtering, user review, limited retention |
| Unauthorized access | Scoped OAuth and explicit permissions |
| Invalid AI actions | Allowlisted action registry and schema validation |
| Incorrect recipient | Recipient verification and approval |
| Duplicate records | Idempotency keys and checkpoints |
| Prompt injection in messages | Treat external content as untrusted data |
| Token exposure | Encrypted credential storage |
| Unwanted recording | Visible indicators and explicit teaching sessions |
| Partial failures | Persist state, retry safely, reconcile side effects |

## 14. Team allocation

Assuming four developers:

1. Android application, screen capture, share intents and UI.
2. AI pipeline, multimodal understanding and generalization.
3. Workflow compiler, graph engine and database.
4. Integrations, authentication, testing and deployment.

The compiler and execution engine are particularly suitable for a developer with DSA and ML experience.

## 15. 48-hour implementation plan

| Hours | Deliverable |
|---|---|
| 0–3 | Architecture, DSL and API contracts |
| 3–8 | Android teaching interface |
| 3–10 | Backend and execution engine |
| 8–15 | AI workflow generation |
| 10–18 | Sheets and email integrations |
| 15–22 | Generalization and validation |
| 18–26 | Mobile/backend integration |
| 26–32 | Workflow visualization and test mode |
| 32–38 | Approval, error handling and history |
| 38–42 | Test demonstration scenarios |
| 42–45 | UI polish and pitch preparation |
| 45–48 | Rehearsal and backup demo |

For a 24-hour event, prioritize one end-to-end workflow. Build the compiler proof of concept before investing heavily in UI.

## 16. Estimated budget

| Item | Estimate |
|---|---:|
| Existing phone and development tools | ₹0 |
| Database/authentication free tiers | ₹0 |
| AI API usage | ₹0–₹1,000 |
| Hosting | ₹0–₹500 |
| Basic external API usage | ₹0 |
| **Total** | **₹0–₹1,500** |

Planning estimates only; actual pricing, quotas and OAuth requirements must be checked.

## 17. Evaluation

| Metric | Proposed target |
|---|---|
| Workflow generation success | >85% on supported scenarios |
| Variable extraction accuracy | >90% |
| Validated workflow execution success | >95% under normal conditions |
| Time saved | >70% |
| Demonstrations required | 1–3 |
| Manual corrections | <2 per workflow |
| Duplicate records in retry tests | 0 |
| Unauthorized consequential actions | 0 |

Prepare 30–50 varied test inputs, including missing fields, unfamiliar products, multilingual messages and formatting differences. These are targets, not achieved results.

## 18. Live demo

1. Manually process an order while FlowForge observes an authorized demonstration.
2. Show the generated graph, variables and approval checkpoint.
3. Ask a judge to provide a previously unseen order.
4. Execute the learned workflow and show the actual spreadsheet entry, invoice and draft.
5. Provide an ambiguous or invalid order and demonstrate safe clarification instead of hallucination.

## 19. Risks and feasibility

| Challenge | Difficulty | Approach |
|---|---:|---|
| Arbitrary screen understanding | 10/10 | Restrict supported teaching scenarios |
| Variable generalization | 9/10 | Examples and clarification |
| Mapping observations to actions | 9/10 | Typed action registry |
| Universal integrations | 10/10 | Connector-based architecture |
| Reliable execution | 7/10 | Deterministic DAG engine |
| Ambiguity | 8/10 | Validation and user feedback |
| Android restrictions | 9/10 | Supported APIs and explicit consent |
| Privacy | 8/10 | Local processing and selective sharing |

Subjective assessment: innovation 9/10, technical depth 10/10, demo potential 10/10, commercial potential 9/10, full-product feasibility 6/10, restricted MVP feasibility 8/10. These are not validated market or engineering results.

## 20. First milestone

Build a proof of concept that accepts a demonstration, generates a workflow JSON, validates it and executes it against real APIs. Prove that the same learned workflow works on unseen inputs before expanding the mobile interface.

**FlowForge is an AI that watches you solve a problem, understands your solution, converts it into a reusable program and executes that program whenever you need it again.**
