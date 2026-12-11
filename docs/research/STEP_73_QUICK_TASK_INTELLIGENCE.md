# STEP 73 — Quick Task Intelligence

Base 9d47444; CI #89 success: 611 JVM tests across 16 modules, 27 Python checks, build successful, no APK. Device, SQLite migration and real server synchronization acceptance remain open.

## Research and adoption
- Todoist Quick Add: https://www.todoist.com/help/todoist/features/use-task-quick-add-in-todoist-va4Lhpzz and https://www.todoist.com/it/help/todoist/product-updates/a-cleaner-simpler-quick-add-june-29-PuIpiLmLh — project/date/assignee and optional detail controls; adopt progressively disclosed composer, not unconfirmed natural-language interpretation.
- TickTick Add Tasks: https://help.ticktick.com/articles/7055782422935240704 — compact quick add, priority and date shortcuts; use explicit date.
- Microsoft To Do: https://support.microsoft.com/en-us/todo/add-due-dates-and-reminders-in-microsoft-to-do — Today, Tomorrow, pick date; retain explicit undated mode.
- GitHub tasks/tasks GPL-3.0 https://github.com/tasks/tasks/releases and https://github.com/tasks/tasks/issues — Android and recent release activity including Kotlin/AndroidX updates; reference only, no GPL code.
- Joplin AGPL-3.0 https://github.com/laurent22/joplin and https://joplinapp.org/help/about/changelog/android/ — quick capture and offline sync, active changelog includes validation and save locking fixes; React Native unsuitable for existing Views; reference only.
- Material Components Android Apache-2.0 https://github.com/material-components/material-components-android/releases and https://github.com/material-components/material-components-android/issues — existing Views library, maintenance mode and known component issues; use pinned existing dependency, no upgrade.
- Documentation, release and issue evidence preliminary, not full dependency/security audit. No code copied. No external service. No measured competitor tap counts.

## Implementation
Shared OperationsQuickTaskDialog in feature:centrocantiere; Home/Jarvis wrapper and calendar adapter use canonical QuickCaptureRequest. Required: title, scope, explicit timing (defaults visible to today or selected calendar day). Collapsed optional duration, category, notes/materials text and referent label. Suggestions are real same-scope titles only. Save & another retains site and chosen date, resets title/notes/category/referent/duration and creates new UUID. Retry freezes exact payload; no double write. Scope checks on hosts. Existing owner field is a label, NOT a payroll/crew assignment. No database or wire schema modifications. No arbitrary NLP inference.
Open: actual personnel UUID assignment, structured priority/materials/attachments, explicit reminder linkage and timed workflow model (separate Agenda editor still handles timed appointments with duration and reminders); must not create duplicate workflow/Agenda records. Device usability and live sync not yet tested. No APK.
