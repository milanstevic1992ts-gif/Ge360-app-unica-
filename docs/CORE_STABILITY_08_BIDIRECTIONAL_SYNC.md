# GE360 Core Stability — Step 08

## Scope
Controlled, manual bidirectional pilot for Messaggi (message templates). Existing push/state API unchanged. Pull reads GET state then GET module/messaggi, not bulk POST pull, to avoid fetching unsupported business modules or huge responses. Requires an endpoint-bound previously acknowledged local fingerprint, positive known revision, exact canonical match to previously acknowledged server checksum, strictly newer server revision, and no pending Messaggi push. Other divergent module names can be displayed on a successful preview but are not imported. No adoption on reinstall/unknown baseline. No server reset, force or automatic merge.

## Safety
- Strict supported payload/schema, required fields and types, bounded rows/strings; recompute Python canonical SHA-256 for the restricted integer/string/boolean schema. Verify state revision/checksum against fetched module. Reject changed preview before apply.
- Explicit confirmation of replacement (including deletions) of message templates only. Transactional compare-and-replace inside SQLite; preserve incoming timestamps and metadata, verify export checksum before commit. No generic restore importer.
- Persist private metadata marker before local mutation. Push blocked while marker exists. After interruption, only exact before/target state and same remote revision/checksum can be retried/finalized by explicit confirmation; any third state blocks. No automatic replay. Store authoritative local hash/revision/checksum and remove marker in one synchronous preferences commit.
- Existing operation gate and running flag shared. No database schema/version change. No backend modification.

## Limits
Only Messaggi applies incoming data. Remaining modules need domain-specific merge, attachment and UUID rules; no claim of general bidirectional import. No global atomic transaction between SQLite and prefs; marker is conservative recovery. If remote advances during interrupted pull, explicit reconciliation is required (future step). A server update after fetch is possible and detected on later sync; cannot guarantee a server lock. Template numeric IDs are regenerated on replacement; stale editor save fails explicitly and keeps its text open. Concurrent UI edits still require real-device testing. Preview counts only, not a row diff. Full Android, SQLite concurrency, real backend and recovery tests mandatory before merge. Twelve new JVM tests (six policy, six snapshot/protocol); includes a canonical hash fixture calculated independently in Python.

Diagnostics reports an interrupted pull separately from the push outbox. Local Kotlin/JVM harness passed six policy scenarios with exact PullSafety.kt Git blob 42c6337079022de51bd6483a1ac55753d4a00fb9; JSON tests and actual Android transactions remain unexecuted.
