# STEP 30 — UX Final Audit

Date: 2026-12-08. Branch audit/step-30-ux-final. Base STEP 29 4c7c505ea022048a8b596167b157e82d25543ccc; main baseline ed8aa38f084535555df8283a06d4dfab7ca08b4e. Base comparison: 79 commits ahead, 0 behind, 220 files returned. No merge or production rollout.

## Evidence available before this commit
- STEP 28 exact commit 727ea8fbbefc21777e5f0a8891f2566e3357fff2: run 47796611205, job 146551830329 completed successfully. 420 JVM tests in 15 modules, zero skips; 25 Python self-tests, debug build, package/signature verification, SQLite instrumentation, startup smoke (TotalTime 3280 ms), exact APK recheck. Debug artifact 16049117701 (expires 2026-12-14); not a STEP 29/30 artifact.
- STEP 29 run 48023988922: self-tests and static/JVM regression passed when checked, full build/emulator not yet verified.
- STEP 30 changes require new evidence. No previous run is proof of this commit.

## Source audit and fixes
- Filter strip buttons had fixed 48dp height despite the adaptive outer container. Use wrap content, preserving the minimum target.
- New survey dialog now scrolls on small screens and with the keyboard.
- Add mandatory UI navigation smoke to the existing RC gate, after SQLite/startup and before evidence upload. It uses only an isolated emulator with fresh app data. Verify actual Activity, archive and global + for each of the three main modules, cancel and confirm empty archives, back navigation, night theme with 1.5x font and screenshot evidence. No business record saved. Collect XML/screenshots and fail closed. No change to prior gates or APK hash check. Helper self-tests cover bounds and target selection.
- Do not interpret an XML element or screenshot as visual approval. No actual physical-device validation or backend inference test has been done in this phase.

## Final manual acceptance — all pending
| ID | Scenario | Expected |
| --- | --- | --- |
| UX01 | 320/360/411dp, light/night, 1x/1.5x/2x type; landscape; TalkBack | No overlap, clipped controls, unreadable content or duplicate announcements |
| UX02 | Home, quick add, all tabs, Back, recovery, FAB and rotation | Correct destination; no duplicate activities or lost edits |
| UX03 | New draft → catalog → quantity/price → save → reopen; cancel and protected quote | Correct totals, no writes on cancel, no unauthorized changes |
| UX04 | Jobsite selection → operational hub → reports, costs, summary | Correct UUID, separate financial sources, no guessed values |
| UX05 | All room modes, openings, multiroom binding, stale review | Canonical quantity and explicit confirmation |
| UX06 | Contextual Jarvis, missing data, HTTPS opt-in, unavailable server, general approval | No context upload without opt-in, no contextual writes, verified receipts |
| UX07 | Long archive, keyboard, memory/ANR, process death, offline/restore | Measure real device; no data loss |
| UX08 | Previous core audit A01–A10 on isolated realistic data | All passed before production |
| UX09 | Production signing certificate and version compatibility | No uninstall/downgrade; operator approves release |

Version remains 0.21.25 (2126); candidate is DEBUG, not a production update. Final artifact only if exact commit passes gate. Never install over live app without signature check and verified backup. No database or backend changes. No merge to main, no release tag.
