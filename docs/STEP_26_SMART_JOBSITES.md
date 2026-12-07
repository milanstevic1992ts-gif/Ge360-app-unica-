# STEP 26 — Smart Cantieri

Base STEP 25 6ac622c5851d6a753ee6fb46c78935733cad1293; RC gate passed.

- Archive: Signature header/search/filters, reusable compact rows, explicit overflow, one background list read per refresh, no view for every record at once. Archived sites remain separate; existing close/reopen confirmation, backup, detail, delete and state workflows retained.
- Center: operational actions first, compact real V12 issues (critical before warnings, max three), full controls expandable; planning, documents, economic and summary sections. No artificial progress or financial metrics.
- Summary is on demand, background read-only with owned helpers and failure state. Pulse uses bounded GeReadLoader, cancelled on stop/destroy. No unbounded new worker on every refresh.
- Existing economic sources retained, income/expense/balance separate from labor, canonical document counting unchanged. Existing actions remain; no new DB schema. UUID lookup now takes precedence over local ID when navigating to hub.
- Manual verification required for actual devices, accessibility, archive actions, back navigation, errors, repeated refresh and economic values. Unit test for compact signal order and retention. RC gate required.
- Spese/entrate and compensi shortcuts open their existing registers; no new scoped finance filtering is claimed. Cantiere totals remain scoped in the summary and cost analytics.
