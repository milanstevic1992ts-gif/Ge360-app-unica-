# STEP 62 — Live Operations Dashboard (NO APK)

Base STEP 61 bb4d236: push #57 and PR #58 successful. Main unchanged.

- The actual startup TodayFragment now starts with the operational workflow board, before search, shortcuts and other panels.
- Existing workflow tasks and legacy company Home reminders are grouped by their canonical jobsite UUID. Archived sites are excluded; tasks with no date are explicitly labelled, never treated as scheduled. Future dated work is counted, not presented as due today.
- Completion/reopening uses the guarded STEP 61 transaction, on the IO pool; the checkbox waits for confirmation. Last completion can be undone; persisted completed-today is derived from actual TASK_STATUS events in local day boundaries, not last edit time. Historical completion events remain in the original store.
- Blocked tasks are visible but require an explicit source status edit; excluded tasks are not counted. Day-plan progress is based on explicit today dates only; warnings mark partial results. The legacy Agenda priority panel filters duplicate workflow UUIDs only when represented on the board. Non-workflow Agenda events, tasks, private masking and other deadlines stay in their existing owner and panel.
- Existing timers, team, economic dashboard, navigation and customization remain available. No schema, financial, backup or sync protocol change.
- Four JVM policy tests cover grouping, chronology, completion evidence, excluded/blocked state, and identity protection. Existing regression gate runs tests-only on push and PR.
- Limits: quick creation, arbitrary workflow dates, categories, assigned UUIDs and calendar editing are STEP 63–65; legacy Agenda tasks still use their original UI. Device accessibility, real SQLite event/rollback, concurrent sync and ULTRON verification remain pending. Large completed-day lists and many jobs need device performance measurement. No APK.
