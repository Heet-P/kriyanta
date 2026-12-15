---
version: 1
slug: "app-index-html"
primary_target: "app/index.html"
related_targets: ["app/src/ui"]
---

# Kriyanta prototype app (phone + brain panel)

Scope: app/index.html and everything under app/src/ui. Mode: Operate. Audience: Indian small-shop owners (phone) and hackathon judges (1920x1080 video, deck screenshots, live link on phones). Job: Teach -> Review -> Run, visibly. Proof: the hero demo script in docs/SPEC.md. Constraints: engine/store owned by another agent; must work on real Android under 600px.

## Direction contract

THESIS: A workflow is a railway route. Kriyanta draws every learned task as a line of stations and runs it like a train through signals, refusing the purple-gradient "AI magic" dashboard: here every step is a named station you can see, stop at, and approve.

OWN-WORLD: Indian Railways signage. Coach-navy shell (#13294B family) on the desktop stage; station-board chrome yellow as the one accent, always carrying black lettering; light cool-white work surfaces; state spoken in signal aspects (green proceed, yellow caution/running/waiting, red stop/REC, slate for deduplicated). Flat plates, square-ish 6px corners, no gradients or glass. Bilingual labels: a small Devanagari line above English section names, as on station boards. Mukta for UI (Latin + Devanagari), JetBrains Mono only for keys, JSON and data.

STORY: The judge sees a real phone with real apps and, beside it, the brain learning: trace -> variables -> route map -> live run. They believe it because values fly from the message into the sheet and the route lights station by station; they act by tapping a notification to run an unseen order.

FIRST VIEWPORT: 1920x1080: navy stage; left third the phone (390x844 frame, Kriyanta home inside); right two thirds the brain panel with a tab strip (Trace, Analysis, Route, Run, History) and the active view; top bar with wordmark, tagline and the primary "Teach a task" action. Under 600px: no frame, phone UI full screen, brain views as a bottom tab.

FORM: Grounded list position 3 of 7 (railway station boards and route charts). seed:0957292e2325c27c. Raises: from metro tiles, one accent owns every live state and zero bevels; from zoo guide map, one motion duration family (220ms UI, 420ms explanatory); from labanotation, step timeline bars whose length is the step's real duration.

FINISH: "unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance"
