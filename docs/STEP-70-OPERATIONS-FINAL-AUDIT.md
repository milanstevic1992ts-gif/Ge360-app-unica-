# STEP 70 — Operations Final Audit (NO APK)

Base STEP 69 5af086f: CI push #81 and PR #82 completed success. Main untouched.

## Static audit and corrections
- 61/62: canonical IDs/status and day event projection retained; atomic task editing/deletion and dependency protection. Existing UI reads limited by GeReadLoader; no additional startup source.
- 63/64: preserve incoming task timestamps on import; omitted vs explicit empty dates kept distinct; reject divergent stale/equal revision, scope or original-date conflicts. No silent duplicate or UUID allocation during task import. Atomic estimate/template application; task-plan edits/deletion atomic. Legacy checklist delete handles error.
- 65: reject divergent same/older revision crew preset/availability instead of silently ignoring. No change to payroll.
- 66: new preflight validates effective graph of restored plans and tasks, rejects cycles and invalid managed cross-site/missing prerequisites; old local dependency/model fields cannot be silently lost by replace of an older backup. Managed plans cannot be removed via old editor. Missing managed plans still fail closed at runtime.
- 67: source projections remain read-only except explicitly confirmed action; no reservation, inventory or legal assertions.
- 68: report remains saved textual snapshot; PDF shared print palette from fix c926160. Legacy report editor remains a separate write path.
- 69: local briefing independent of Ollama; voice only creates a reviewed QuickCapture draft; aggregate server analysis is HTTPS dryRun, no remote mutation.
- New restore preflight checks crew member and availability identity/capacity, duplicate keys and same-task date preservation. Existing full archive recovery remains intact; no schema migration, no APK. Ten new JVM policy tests.

## Release blockers / real environment verification
- Data Hub is guarded snapshot PUSH, not general bidirectional merge. Existing contract excludes taskPlans and operationalTemplates in sync v1. Do not silently extend without matching verified backend capability/version, checksum and mixed-version round-trip tests. Crew arrays and operations dates need server verification. No backend changes, no claim of Android–Debian sync completed.
- Need real SQLite upgrades v1→4 and v1→6, crash/rollback and encrypted ZIP round-trip, including legacy replace and conflicts, actual cross-module transactions. JVM tests and static gates are not Android integration tests. Existing DailyStore import writes rate preferences outside SQLite rollback; existing recovery coordinator needs device test. Existing legacy assignment/report paths and plan edits need further concurrency review.
- Test actual Android screen reader, large text, one-hand use, rotations and process death; voice provider and PDF rendering; realistic large dataset startup and latency. Do not claim measured performance. Jarvis server may ignore dryRun; audit server authorization and receipt without business writes.
- Full audit is not release certification. Keep draft PR, main unchanged, no APK; obtain green CI and real device/server acceptance before production.
