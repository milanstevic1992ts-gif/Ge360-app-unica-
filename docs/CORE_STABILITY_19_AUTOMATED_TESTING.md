# GE360 Core Stability — Step 19: Automated Testing Engine

Base: Step 18, 8eb48becd25904342fb54a07d889a6e3fe4d77db. No app data, runtime source, DB schema, APK version or backend edits.

## Findings and changes
- Existing workflows were manual. The APK workflow allowed the test step to fail and could upload the debug artifact before the final failure step. It also omitted modules with tests. The new regression workflow runs on Step 19 push and relevant PR targets; the manual APK workflow now blocks upload immediately on regression failure.
- Baseline is 15 JVM modules; future source-bearing test modules are discovered automatically. All static scripts run and report failures. Gradle uses --continue, --rerun-tasks, --no-build-cache; missing, malformed, failing or entirely skipped JUnit module reports fail the gate. Partial skips are reported, not forbidden. Gradle exit status remains authoritative. Local runs should use a clean checkout; reports do not certify every individual source class or coverage.
- Correct stale literal checks: Step 18 proactive JSON safety now uses strict boolean false; Step 11 economic calculation uses integer cents and the DailyStore is opened in background with context. Assertions remain linked to the new implementations.
- Eight Python gate self-tests exercise report validation and module discovery. Existing JVM suites are not replaced. Separate optional manual Android API 35 instrumentation job runs existing SQLite tests against disposable emulator databases. No signing secrets, real backend or real user data.

## Running
Python 3, Bash, JDK 17, Android SDK 35 and Gradle 8.9 required.
- python3 -m unittest discover -s scripts -p 'test_core_stability_gate.py'
- python3 scripts/run_core_stability_tests.py --static-only
- python3 scripts/run_core_stability_tests.py
- GitHub Actions: GE360 Core Stability Regression; enable sqlite_emulator for instrumentation.
- Local emulator: gradle :core:common:connectedDebugAndroidTest --stacktrace

## Release gate / remaining manual scenarios
Do not merge or publish on the basis of static checks alone. Require green JVM + debug build and SQLite instrumentation, then validate on a disposable Android profile and test backend: encrypted backup/restore with interruption and wrong key; UUID conflict and lost sync ACK; offline/restart and server divergence; estimate cents, expenses, compensation, stock reconciliation; Jarvis wrong receipt, timeout, lost response, expired session and actual Ollama/Debian connectivity. Record environment, commit, evidence and result. No production data. End-to-end tests, migration fixtures for every real store, device lifecycle, performance and actual backend/Ollama are not yet automated by this change. CI policy is not branch protection; no merge.

## First CI remediation
Initial run 47642348272: gate self-tests passed, 12/14 static checks and 7/15 JVM modules executed; compilation failed in backup and compensation. Replace unavailable SDK O_DIRECTORY with read-only open plus fstat directory verification, retaining fsync and error propagation. Import EconomicEngine to avoid lambda `it` package shadowing. Static migration gate recognizes Step 10's preserving helper and concrete migrate override; proactive gate checks Step 17 deferred scheduling plus pending-restore guard. No DB schema changes. Repeat CI required; first run did not produce an APK.
