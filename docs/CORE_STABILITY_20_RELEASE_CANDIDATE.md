# GE360 CORE STABILITY — STEP 20 / Release Candidate

Status: engineering candidate, NOT a production release. Base STEP 19: 969cf963fd71896e82466b91518742b14ed62c95. No app runtime changes, schema changes, credentials, signing key, APK version change, release/tag, main merge or deployment in this step.

## Initial audit
Step 19 first run 47642348272 failed correctly: backup O_DIRECTORY and compensation Kotlin name shadowing, two stale static checks. Corrective commit 969cf963... preserves fsync and directory validation, uses an explicit EconomicEngine import and updates static checks. The corrected run 47642833881 was in progress at Step 20 preparation; do not infer green status.

## Automated gate
The dedicated branch workflow runs the Step 19 regression gate, builds debug APK, verifies package, version, launcher, ZIP structure and signature, runs mandatory Android API 35 SQLite instrumentation and verifies six named test cases from XML. Installs the same debug APK only in a clean disposable emulator, checks launch result, process liveness after eight seconds and crash log, then checks the APK hash again. A candidate artifact is uploaded only after the automated checks succeed, with SHA-256 and actual checkout/run identity; no production signing or publishing. A startup smoke test does not certify every screen, lifecycle or ANR. Emulator and real-device behavior can differ. The existing manual debug build workflow is not a production release route.

## Consolidation matrix / manual acceptance
Record PASS/FAIL/BLOCKED, exact commit, APK hash, test device/Android, backend commit, Ollama model/version, date, tester, and sanitized evidence. Any missing mandatory check blocks production. Never use live customer data or secrets in GitHub evidence.

| Area | Mandatory acceptance before production | Evidence |
| --- | --- | --- |
| 01–04 Backup | Destination write failures, concurrent backup, interrupted restore, wrong encryption key, verified restore on another disposable profile | pending |
| 05–09 Identity and sync | UUID collisions, offline restart, lost ACK, revision divergence, explicit conflict resolution; no silent overwrites | pending |
| 10 SQLite | All real store upgrade paths from supported versions, transactions, rollback, unsupported downgrade preservation; emulator six-case gate is only a subset | pending |
| 11–14 Financial integrity | Known cent totals, quote snapshots, compensation/payment reconciliation, stock and material returns | pending |
| 15–17 Runtime | Navigation, cold/warm start, lifecycle, RAM and long scrolling on target phone; unauthorized and invalid Bridge requests | pending |
| 18 Jarvis | Real Debian/Ollama, offline/timeout, stale session, wrong/missing receipt, no accidental action/replay; model text is not verified fact | pending |
| 19–20 Regression & build | Green full CI for exact SHA, SQLite, emulator smoke and repeatable signed production package verification | pending |
| Upgrade and rollback | Backup verified and tested restore; upgrade with same canonical signing key and non-decreasing versionCode; no blind APK downgrade or uninstall | pending |

## Release and rollback procedure
1. Keep current production app, canonical key and a verified encrypted backup unchanged. Run all acceptance scenarios on isolated test data.
2. Review the stacked PRs in order and re-run all gates on the final integrated commit. A passing branch run is not proof of a later merge commit.
3. Separately approve the production version/versionCode and sign the release artifact using the existing canonical key outside Git; verify application ID, signature certificate match, SHA-256 and upgrade on a disposable copy. Debug APK uses a different signing key and must never replace a production installation via uninstall.
4. Only after explicit acceptance and approval, distribute the signed release; retain previous verified artifact and backup securely. If issues occur, stop rollout; assess database compatibility and restore on an isolated copy first. Do not clear application data, force sync or restore over live data without confirmation.
5. No automated tag, release, merge, or branch protection changes. Workflow policy does not guarantee GitHub repository settings enforce checks.

## Reproduction
Use JDK 17 / Gradle 8.9 / SDK 35. python3 -m unittest discover -s scripts -p 'test_*.py'; python3 scripts/run_core_stability_tests.py; gradle :app:assembleDebug; bash scripts/check_rc_apk.sh; on a fresh isolated emulator only, bash scripts/run_rc_emulator.sh. See Actions: GE360 Release Candidate Gate.

## Second CI remediation
Step 19 run 47642833881 failed at Backup and Jarvis compilation: both consumers lacked core:common on the compile classpath after Step 10 introduced public PreservingSQLiteOpenHelper supertypes. Add explicit project dependency in both modules; no database helper or store behavior changes. 12/15 JVM modules produced reports; full rerun is mandatory. The Step 20 branch includes these Gradle fixes, so the opening no-runtime-change statement remains true for Kotlin sources and database schema.
