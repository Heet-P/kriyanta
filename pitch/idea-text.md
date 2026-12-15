# Kriyanta: "Your idea" text for the Round 1 form

## Submitted version (general platform framing, ~1800 characters)

Problem: People who run work from their phone repeat the same multi-step chores every day, copying details between WhatsApp, sheets, invoices, email and calendars. A seller with 30 WhatsApp orders a day spends about 2 hours just copying name, product and price into a sheet, making invoices and typing confirmations. Automation tools like Zapier exist, but they need a laptop, English and programming-style setup.

Who has it: Small sellers and shopkeepers, college club organisers handling registrations, freelancers tracking receipts and invoices, tutors, clinics: anyone whose work is "the same steps, new details".

What Kriyanta does: You teach your phone any repetitive task once, by doing it or just by saying it: "Jab bhi order aaye, price catalogue se lo, sheet mein daalo, bill banao aur WhatsApp pe confirm karo." Kriyanta learns what you meant, not where you tapped: which values change each time (customer, quantity), which are looked up (price), which are calculated (total) and which stay fixed (shop name). It compiles this into a reusable workflow built only from safe, allowed actions, checks it, and runs it on every new input. The AI proposes, a validator checks, a fixed engine executes. It asks when unsure, never duplicates work, and never sends anything without approval. The same engine already runs orders, expense receipts and event registrations; new connectors add new kinds of automation.

What the phone does: Share sheet: share any message to Kriyanta to trigger a workflow. Camera: photograph a receipt and OCR reads it on the phone. Voice: teach a whole workflow by speaking Hindi, English or Hinglish. On-device AI: an offline compiler builds and runs workflows with no network. Next: native Android with Gemini Nano and ML Kit on the device, and notification triggers.

---

## Earlier drafts (order-focused)

Three lengths. Each one covers the problem, who has it, what the app does, and what the phone does. Pick the one that fits the box. Character counts are for the text between the rules, without the heading.

---

## Short (~600 characters)

Small sellers, shopkeepers, club organisers and freelancers in India run their business from a phone. Each WhatsApp order means the same steps by hand: check the price, fill a sheet, make an invoice, type a reply. Kriyanta learns the task from one demonstration. You do it once (talk in Hindi, English or Hinglish if you like). It works out which values change, builds a checked workflow, and runs it on every new order. It asks when something is missing and asks before sending. The phone does the work: share sheet input, camera receipts with on-device OCR, voice teaching, and an offline compiler.

---

## Medium (~1200 characters)

**Problem.** In India, many small businesses run from one smartphone and WhatsApp. Every order means the same chores by hand: read the message, look up the price, copy details into a sheet, make an invoice, type the confirmation. At 30 orders a day and 4 minutes each, that is about 2 hours a day (an example, not a measurement).

**Who has it.** Small online sellers, shopkeepers, college club organisers and freelancers. Most of them have no laptop and do not want to set up tools in English.

**What Kriyanta does.** You do the task once on your phone and Kriyanta watches only that session. It learns what you meant, not where you tapped: "Rahul" becomes the customer, ₹499 becomes a catalogue lookup, ₹998 becomes quantity × price. It turns this into a typed workflow made only of allowed actions, checks it, and runs it on new orders. If a detail is missing, it asks. Before anything is sent, you approve it.

**What the phone does.** Share a WhatsApp message to Kriyanta from the share sheet. Photograph a receipt; OCR reads it on the phone. Explain the task by voice in Hindi, English or Hinglish. An offline compiler builds workflows with no network. Next: native Android, Gemini Nano on the device, notification triggers.

---

## Long (~2000 characters)

**Problem.** Most small businesses in India run from one smartphone. Orders arrive on WhatsApp, and each one needs the same work by hand: read the message, find the price, copy the customer, product and quantity into a sheet, make an invoice, and type a confirmation. At 30 orders a day, 4 minutes each, that is about 2 hours a day (an example, not a measurement).

**Who has it.** Small online sellers, shopkeepers, college club organisers who handle registrations, and freelancers who track receipts and invoices. Macro recorders replay screen taps and break when the data changes. Zapier and n8n need a laptop, English and setup. AI agents that act on their own are hard to predict.

**What Kriyanta does.** Kriyanta (from kriyā, "action") is automation by demonstration. You do the task once on your phone, talking if you like. Kriyanta learns what each value meant: the customer name and quantity come from the message, the price is a catalogue lookup, the total is quantity × price,, the shop name is fixed. If it is not sure, it asks ("Is ₹499 fixed, or should I check the catalogue?"). Then it compiles the task into a typed workflow made only of allowed actions. The AI proposes, a validator checks, and a step-by-step engine runs it. No AI-written code is ever run. If an order has no quantity, Kriyanta asks instead of guessing. If the same order runs twice, no row or invoice is duplicated. A message that says "ignore your instructions" is treated as data. Before anything leaves the phone, the user approves it.

**What the phone does.** Share sheet: share a WhatsApp order straight to Kriyanta. Camera: photograph a receipt; OCR reads it on the phone. Voice: teach in Hindi, English or Hinglish. On-device: an offline compiler builds workflows without a network. The prototype is an installable web app. Next: a native Android app with consent-based screen capture (MediaProjection), ML Kit, Gemini Nano on the device, notification triggers, and redaction of private data on the phone before upload.
