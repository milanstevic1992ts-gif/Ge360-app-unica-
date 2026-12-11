# STEP 74 — Smart Scheduling
Base a291d7a; CI #94 success, 622 JVM tests / 16 modules, 27 static checks, no APK. Device / migration / live Debian acceptance still open.

## Software Intelligence
- Google Calendar Android help https://support.google.com/calendar/answer/72143?co=GENIE.Platform%3DAndroid — drag reschedule; community thread https://support.google.com/calendar/thread/352555758/i-can-t-drag-and-drop-events-to-change-date-time highlights gesture discoverability. Keep accessible button fallback.
- Todoist https://www.todoist.com/help/todoist/features/use-the-calendar-layout-in-todoist-lPHRQTu0o and https://www.todoist.com/it/help/todoist/product-updates/2026-changelog-HD3jJAtLd — quick postpone, recurrence and drag bug fixes. Use explicit dates, no silent recurrence rule.
- Jobber https://help.getjobber.com/en/articles/new-schedule/ — crew availability and drag; advisory conflicts only, no automatic dispatch.
- FullCalendar standard MIT https://fullcalendar.io/license, https://github.com/fullcalendar/fullcalendar/releases, https://fullcalendar.io/docs/eventDrop — release activity, drag bugs, revert on failure. Web stack / premium restrictions, no code imported.
- Kizitonwose Calendar MIT https://github.com/kizitonwose/Calendar/releases and https://github.com/kizitonwose/Calendar/issues — Android Views compatible, current layout/performance reports; existing native grid retained.
- Tasks.org GPL-3.0 https://github.com/tasks/tasks/blob/main/CHANGELOG.md — recurring reminder and copy duplication fixes; architecture reference only, no GPL code.
No new dependencies, no vendor source copied. Preliminary project review, not exhaustive security or dependency audit. No measured competitor tap counts.

## Implementation
Native local drag state and date cells/hour rows, accessible buttons, time/date moves preserve UUID and duration. Revision checked in existing transaction. Preflight shared personnel UUID overlap across active sites; exclusive interval ends; unknown time/duration potential conflicts; advisory, not a reservation or guarantee (concurrent changes possible). Exact prior status undo via revision check; no time/payroll changes. Bounded repetition of manual quick tasks, deterministic IDs per command, all-or-nothing transaction, no evidence/attachments or work-pack links copied, retains assignment/material references and reminder. No infinite recurrence rule or series editing. No new DB columns, canonical existing workflow JSON. No actual device drag/notification test, no real server sync. Jarvis integration and editing assignments on existing tasks not included in this candidate; full recurrence series management pending. No APK.

## Assignment and Jarvis follow-up
Existing open tasks can be reassigned to active personnel by UUID with revision checks and advisory overlap preview. Removing unavailable references requires explicit confirmation. No payroll or crew assignment copies. Jarvis shows up to five local candidate date hints over seven days; only assigned tasks without date, overdue or with recorded overlaps; skip known impediments/technical checks, suppress when reads are partial. No automatic changes or names/UUIDs sent to server (aggregated count only). Added policy test. Finite recurrence remains independent tasks rather than an editable series. Device and server acceptance remain open. No APK.
