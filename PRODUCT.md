# Product

<!-- impeccable:product-schema 1 -->

> Inferred from docs/SPEC.md, docs/original-plan.md and the orchestrator's brief. No user interview ran (the UI agent ran as a subagent with no question tool). Every section below is inferred; confirm or correct.

## Platform

web

(Mobile web PWA shown inside a phone frame on desktop; full screen on phones under 600px. Android-first in spirit.)

## Users

- Primary (inferred): Indian small-business owners who run their shop from a phone (example: "Sharma Fashion House", a clothing seller who takes orders on WhatsApp). They copy order details from chats into a sheet, look up prices, make a bill, and send a confirmation, about 30 times a day.
- Secondary (inferred): hackathon judges (smartphone-brand productivity track) watching a 1920x1080 demo video, reading pitch-deck screenshots, and opening a live link, possibly on their own phone.

## Product Purpose

Kriyanta (Sanskrit *kriya*, action): "Do it once. Never do it manually again." Automation by demonstration. The owner does the task once on the phone; Kriyanta learns the meaning (variables, lookups, derived values, constants), compiles a typed and validated workflow, and runs it deterministically on new inputs, asking before anything leaves the phone. Success: an unseen Hinglish order becomes a sheet row, an invoice PDF and an approved WhatsApp confirmation without manual work, and ambiguous or hostile inputs produce a question, not a guess.

## Positioning

Not a macro recorder (it learns meaning, not taps) and not a free-roaming AI agent (it runs only allowlisted, validated actions with approvals and idempotency keys). "The AI proposes, the compiler verifies."

## Operating Context

Teach, Review, Run. Simulated phone apps (Chats, Catalogue, Sheet, Invoice, Camera, Calendar) are the instrumented teaching surfaces. A "Kriyanta brain" panel shows the live trace, AI analysis, workflow graph and run log. Inputs arrive as WhatsApp messages (Hinglish), receipt photos and event registrations. Web Share Target on Android.

## Capabilities and Constraints

- Three scenarios on one compiler and one engine: orders (hero), expenses (on-device OCR), events.
- Gemini compiler with a deterministic offline fallback; offline badge when used.
- Approval required before outward actions; idempotent side effects (deduplicated on re-run); clarification instead of guessing; prompt-injection text treated as data.
- Prototype: the world is simulated and seeded; no real WhatsApp send (wa.me link only).

## Brand Commitments

- Name "Kriyanta", tagline "Do it once. Never do it manually again."
- Brief: warm, trustworthy, Indian small-business feel; not generic purple AI SaaS; one strong accent; motion that explains.

## Evidence on Hand

- Seed data only (synthetic): Sharma Fashion House, catalogue in rupees, chats from Rahul, Priya, Arjun, Neha, and an injection message. No real customers, testimonials or metrics; do not invent any.

## Product Principles

1. Show the mechanism, not a claim: every value visibly traces back to where it came from.
2. Ask, never guess, before anything leaves the phone.
3. The owner stays in charge: approvals, privacy notice, visible recording.
4. Works on a real Android phone, not only in a demo frame.
