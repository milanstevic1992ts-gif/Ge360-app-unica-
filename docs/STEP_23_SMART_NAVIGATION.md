# STEP 23 — Smart Navigation

Base: STEP 22 99a397d3c15302be1cf5c70f31efcab12329a903. No database or financial policy changes.

## User flow
- Tap Cantieri, Preventivi or Rilievi: the existing operational Activity opens immediately (archive, search/create controls already in that module). No mandatory summary page. Android Back returns to the previous shell page.
- Existing module summaries are preserved under Altro → Riepiloghi. Back from these summaries returns to Altro.
- Global + offers nine explicit creation operations. Existing create extras are reused for floor plans, expenses/income, scanner and agenda. New initial-create extras for jobsites and estimates open the existing editor, without creating any record until the existing save flow runs.
- Existing estimate deep-link takes priority over new estimate intent. Initial-create extras are only handled on the first Activity creation to avoid duplicating forms on rotation/restore.
- Jarvis has a direct shortcut on Oggi; contextual Jarvis is a later step.
- Double-tap guarded until returning to shell. Restore-recovery check retained before launching. Startup still initializes Oggi and noncritical services are deferred; restored legacy summary pages do not auto-launch modules.
- Full dashboard Back returns to Oggi.

## Scope and verification
Existing Activities and their back stacks remain native; a persistent bottom bar inside every feature is not introduced. This avoids rewriting modules and protects data. The previous shell page retains its selection when returning from a directly launched Activity. The summaries and advanced features remain reachable. No APK approved until RC gate and manual acceptance.

Tests: route table, quick action uniqueness, existing static/JVM contracts, build, emulator startup/smoke. Manual acceptance: all five tabs; 9 quick actions; cancel/no records created; explicit save; back from all destinations, summary and full dashboard; double tap, rotation, process restoration and recovery. No claim that these device flows have already been tested.
