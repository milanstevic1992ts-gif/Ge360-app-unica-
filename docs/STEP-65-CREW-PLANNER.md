# STEP 65 — Crew Planner (NO APK)

Base STEP 64 6487b29, CI #66/#67 successful.

- Crew planner reachable from Today team and WeeklySitePlanner. Week/day navigation, existing personnel and site UUIDs, daily/weekly planned hours, reusable named member presets, individual or multi-person assignments, daily availability and explicit holidays/absence. Eight hours per day is a planning default (not a contractual schedule). Multiple sites are a warning, not proven clock-time overlap.
- DailyStore v6 adds crew_presets and crew_availability. Existing personnel_assignments remain authoritative; an entire new batch checks active UUIDs, duplicate even cancelled, available capacity, 24-hour limit, explicit warning confirmation, and commits atomically. No creation of attendance, timers, pay or actual expense. Existing assignment rate is only the existing planned rate snapshot.
- Daily JSON optional crew arrays preserved in export and import; older merge payloads omit fields without deleting them. Real mixed-version backup/ULTRON compatibility is not verified. No task-level personnel UUID link, shift clock times, date ranges for leave, preset edit/delete or automatic availability enforcement for legacy assignment editors in this increment. Existing assignments are never silently removed by an absence. Legacy weekly planner can edit existing assignments; warnings here reflect those records.
- Five JVM policy tests; CI only, no APK. Android migration, transaction rollback, real sync, accessibility, and device QA pending.
