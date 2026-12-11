# GE360 ONE — STEP 61 Operations Foundation (NO APK)

Base validated: STEP 60 d870e77b43a9d4bb6920b50aa2bb98b701e7b5c3; push #55 and PR #56 success.

## Ownership and scope
- JobsiteWorkflowStore remains the sole owner of existing jobsite workflow tasks and history.
- AgendaStore remains the owner of general tasks/events, including existing recurrence and private scope.
- DailyStore owns actual hours and existing personnel assignments; no operational checkbox produces financial or personnel records.
- OperationsWorkflowItem is an immutable non-owning projection keyed by source UUID + scope; no new DB table or migration.
- Execution state and planning date are independent. Legacy workflow Home reminder ISO dates are the only explicit dates projected here; forecasts from TaskScheduleEngine are not actual appointments.
- Checkbox completion/reopening is transactional with existing workflow history. Revision and original scope/status are checked. Blocked and excluded items require an explicit source status change. Reopening resets to TODO. No delete, no automatic dependent task launch.
- No changes to backup format, sync protocol, Jarvis, payroll, or APK workflow.

## Proposed sequence
61. Core ownership, projection and guarded completion command (this PR).
62. Operations Today dashboard: group by source jobsite; check, history and undo, explicit error states.
63. Quick Add, categories and general tasks; reusable suggestions.
64. Persistent scheduling metadata, original-date history, migrations, backup/sync compatibility.
65. Smart calendar day/week/month, filters and accessible rescheduling.
66. Crew planning and overlap checks, independent from actual pay/hours.
67. Workflow templates, configurable dependencies and technical waiting.
68. Logistics view, material/equipment/FIR/DDT links without duplicate inventory or accounting writes.
69. Jarvis Operations suggestions, confirm-before-write, offline conflict handling.
70. Final audit, regression, migration/backup/sync and device QA.

## Validation
JVM policy tests cover independent date/status, reopening, stale/wrong scope, blocked/excluded, invalid dates/status. CI runs existing regression gate tests-only on push and PR. Android SQLite transaction/rollback, concurrent sync, device interaction and end-to-end backup/restore remain to be verified; no claim of device certification. The adapter is not yet wired to UI.
