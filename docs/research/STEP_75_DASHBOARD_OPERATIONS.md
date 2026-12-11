# STEP 75 — Dashboard Operations Revolution
Baseline b2f56fd, CI #99 SUCCESS (632 JVM tests, 16 modules, 27 static tests, no APK). STEP 74 runtime device and Debian tests remain open.

## Software Intelligence
- Todoist Today/priority: https://www.todoist.com/help/todoist/get-started/plan-your-day-with-the-today-view-UVUXaiSs and https://www.todoist.com/help/articles/set-a-priority-in-todoist-Wy82Jp — daily scope and urgency.
- Jobber mobile Home: https://help.getjobber.com/en/articles/home-in-the-jobber-app/ — today's appointments and attention list; mobile schedule prefetch https://help.getjobber.com/en/articles/jobber-app-basics/.
- ClickUp My Work: https://help.clickup.com/hc/it/articles/18947060934423-Usa-la-scheda-My-Work-in-Home — focused tasks and reminders.
- Tasks.org GPL-3.0 https://github.com/tasks/tasks/blob/main/CHANGELOG.md — duplicate import fixes and filter handling; no GPL source imported.
- Material Components Android Apache-2.0 https://github.com/material-components/material-components-android/blob/master/LICENSE and https://github.com/material-components/material-components-android/releases — accessibility 48dp focus and touch targets; Views library now maintenance mode; existing production dependency retained.
- Kizitonwose Calendar MIT https://github.com/kizitonwose/Calendar/releases and https://github.com/kizitonwose/Calendar/issues — native calendar patterns retained from STEP 74; no import.
Preliminary compatibility and release review, not exhaustive upstream dependency/security audit; no measured competitor tap counts. No new dependency or copied code.

## Implementation
Modify actual landing TodayFragment, no new dashboard store. Put task capture and three actionable counters before navigation; compact operational tools menu. Focus, today, overdue, attention, undated, future and completed filters, site and personnel UUID scopes, global progress unaffected by filters, warning for partial sources. Display actual personnel labels, priority, time and materials count. Bound initial rendering to five sites, four tasks per site, explicit expansion. Exact-state undo uses STEP 74 command. Tomorrow uses same revision/confirmation-key checked command and explicit confirmation, no stock/payroll writes; skip blocked/technical tasks. Exclude completed/archived sites from active dashboard and capture choices. Suppress future workflow agenda duplicates independently of selected filter. Existing async loader retained. No DB migration. New policy tests. Device UI, TalkBack, startup timing, real backup and Debian sync still unverified.
