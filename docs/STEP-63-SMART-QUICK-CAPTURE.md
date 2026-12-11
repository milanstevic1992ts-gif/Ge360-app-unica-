# STEP 63 — Smart Quick Capture (NO APK)

Base STEP 62 ecea3e1, push #61 and PR #62 success.

- Quick add on real TodayFragment and per-site cards. Title, explicit site/general scope, day preset (default today), tomorrow, date picker, no date. Optional expandable category and description.
- Last successfully used site is remembered locally. Real history title suggestions are scoped and can be reused as a new task. Save-and-another keeps site/date/category and clears title/description.
- One UUID per request; frozen payload retry after uncertain result, transactional task plus original-date event, no overwrite of different payload. Canonical site checked just before write; archived/missing site rejected. No implicit general fallback.
- Existing workflow task owns the data. Existing reminder date token and phase label keep old agenda, backup and sync wire fields intact; no schema migration. This compatibility encoding is deliberate and only applies to newly captured manual tasks. Later STEP 64 needs dedicated scheduling metadata and reschedule history for all tasks; do not overwrite existing workflow template IDs.
- No automatic hours, payroll, stock, expenses or assignment. No network dependency for capture.
- Five JVM policy tests. CI tests-only, no APK. Device tests for dialog/lifecycle, SQLite rollback/idempotence, concurrent cross-store archive race, backup/restore and ULTRON synchronization remain necessary. Last-site preference is local; no claim that in-flight draft survives process death or that historical title suggestions are real-time within the same dialog.
