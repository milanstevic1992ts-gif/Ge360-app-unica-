# STEP 24 — Home Intelligence

Base: STEP 23 eaf17d12b716a4f9c3d8869a1066764abda3d5d9; RC gates for steps 22 and 23 completed successfully before this step.

- Oggi uses Signature surfaces, current date, compact header, priorities, actual active jobs and running timers, direct creation/expense/photo/scan actions, direct Jarvis access and organization shortcuts.
- AgendaDayPlan and canonical source keys are preserved; overdue, today and persistent/urgent undated reminders are read from existing records. No synthetic jobs, progress percentages, notifications, or AI conclusions.
- Partial AgendaSourceProjection warnings and read failures remain visible; an incomplete empty result never claims the day is free. Jobsite and timer errors are independent.
- Read-only projection, bounded GeReadLoader, deferred work, cancellation on stop/destroy, resource closure. No new database or migrations; no writes to business records on opening Home.
- Up to three priorities and two actual active jobs, timer-linked jobs ranked first without guessing an exclusive current site. Full operational views remain reachable.
- Direct creation uses STEP 23 routes; full dashboard remains available. No automatic timer control or contextual Jarvis mutation in this step.
- Tests: JVM projection priority/partial failure/job ranking; updated static startup guard to require bounded loader and cancellation rather than old geLoad; existing RC gate. Manual checks: small/large phone, light/night, rotation, partial reads, real data, button routes and startup. No device approval until validated.

