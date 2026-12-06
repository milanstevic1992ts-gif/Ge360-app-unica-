# GE360 FINAL AUDIT — 01: evidence and acceptance

Date: 2026-12-06. Engineering audit, not approval of production.
Tested Android commit: 6125450c1825d79f3c1367dd526eccc78e9b957b.
Main baseline: ed8aa38f084535555df8283a06d4dfab7ca08b4e (candidate ahead 67 commits, behind 0; compare listed 178 changed files).
Backend source inspected read-only: GE360-Backend main 37ece6a1b186195d6a7119e31e0662420fe30a65 (version 0.4.0, protocol 2, API 1). The deployed server identity is unverified.

## Verified CI evidence, exact STEP 20 candidate

- https://github.com/milanstevic1992ts-gif/Ge360-app-unica-/actions/runs/47643271608 — candidate push workflow, success.
- Runs 47643276596 (regression) and 47643276597 (candidate PR) success.
- Push candidate job 146062362490: 14 static checks; 15 Python gate tests; 402 JVM tests, 15 modules, zero skips; six required SQLite instrumentation cases PASS; APK debug build, signature verification, exact APK hash recheck PASS. Disposable Android API 35 emulator launch Status: ok, TotalTime 2743 ms; process alive after eight seconds and no matching crash log in this smoke window. Not an ANR, RAM or device-wide performance guarantee.
- Debug APK artifact 15984938799, reports artifact 15985043352; seven-day retention. Artifact SHA-256 from job log: 85f93e6a3a3e6b87216243b7c0a49bda7ee47e7534dff57df8bbb38e74a0250e. This is the APK hash, not the artifact ZIP hash. Debug certificate SHA-256 from log: d07bf27217910d1101d311831c6243612482908e7f2ff277b6425ab2d2d8ba8f. Never assume it matches the canonical release certificate. Verify downloaded APK against SHA256SUMS. No production install.
- The CI evidence above applies to the exact STEP 20 commit only, not future changes or an eventual merge.

JVM counts by module: app 64; core backup 22, bridge 20, common 46; feature attrezzi 53, backup 37, centrocantiere 6, clienti 4, fisco 19, giornata 26, jarvis 35, planimetrie 13, preventivi 43, scanner 2, spese 12.

## Remaining risks found by source/document review
- Backend middleware enforces bearer authentication only when GE360_API_TOKEN is nonempty. The actual deployment must deny anonymous and invalid requests; health is public by design. Android protected calls require HTTPS. A successful health response does not prove authentication or model readiness.
- Backend Ollama status checks the model list; model presence is not proof of inference or correct tool decisions. Jarvis text approval is matched by text/session, not an explicit proposal ID enforced end-to-end. Treat ambiguity as uncertain and do not replay automatically.
- Backup export encryption, Keystore loss, low space, legacy archive recovery and maximum real archive sizes still require device verification.
- Sync still has unresolved server idempotency/concurrency and unsupported conflict encodings. Do not force overwrites. SQLite six-case emulator tests cover generic safety contracts, not all historical real-store migrations or cross-store atomicity.
- Production signing key and approved version are not available here. Do not uninstall production to install debug or blindly downgrade.

## Acceptance matrix — no live customer data
Record exact APK SHA, app and backend commit, OS/device, date, tester, PASS/FAIL/BLOCKED and sanitized evidence locally. All manual rows remain pending.

| ID | Scenario | Expected result |
| --- | --- | --- |
| A01 | Restore encrypted sample archive into disposable profile; wrong password, interrupted restore, low storage and concurrent backup | Verified archive retained, no plaintext external export, no partial success, recovery journal remains actionable |
| A02 | Upgrade a disposable copy of each supported historical DB fixture | Record counts, IDs, financial totals, files and relationships preserved; failed migration leaves original intact |
| A03 | Two test clients, offline edit/restart, lost ACK and conflicting revision | No silent overwrite, no duplicate write, explicit reconciliation and pending marker preserved |
| A04 | Known financial fixture with estimates, hours, payment and inventory movements | Expected cent totals, no double count, immutable historical rates, correct returns |
| A05 | Cold/warm start, activity recreation, background/foreground, timer across process kill, long lists and large photos | No lost timer or UI freeze; record latency and peak RAM on target phone |
| A06 | HTTPS, anonymous/invalid token, configured token, Ollama model availability | Diagnostic script passes; no credential disclosure |
| A07 | Test backend only: real Jarvis read, wrong/missing receipt, stale consent, timeout and lost response | No invented execution, no accidental mutation or replay; uncertain state visible |
| A08 | Trainer, proactive and Firefly against isolated fixtures | Correct authorization, explicit approval and no duplicates after retry |
| A09 | Canonical signed release upgrade on disposable production-like copy | Same app ID/certificate, approved versionCode, verified backup and successful restore without uninstall |
| A10 | Rollback rehearsal on disposable copy | Stop rollout, verify compatibility, restore only confirmed backup; no blind downgrade or data deletion |

## Read-only Debian diagnostic

Run from an interactive terminal on Debian or another machine that can reach the same trusted HTTPS origin used by Android. Use Python 3 standard library only:
```bash
python3 scripts/final_audit_backend.py --origin https://YOUR-GE360-HOST
```
Enter the token at the hidden prompt (never in a command, log, Git or chat). Uses normal TLS certificate validation, no redirect, no proxy, GET only, bounded response size and 15-second socket timeout (not an absolute deadline). Checks health/ready, anonymous and invalid token rejection for sync and AI status, authenticated sync metadata and enabled/reachable configured Ollama model. Does not output response bodies, endpoint, model name or token, does not submit prompts or mutate data. A failed authorization check prevents transmission of the real token. Exact model-name matching is conservative; alias mismatch may require review. Results do not prove all API routes or inference. No real deployment probe has been performed by this audit.

## Release policy
Do not merge or publish production until all mandatory acceptance rows pass, final integrated SHA passes the full candidate gate and the operator explicitly approves signing and rollout. No signing key, deployment, tag, release, version or runtime schema changes in this audit phase. Audit CI reruns separately; do not transfer the old evidence to a new SHA.
