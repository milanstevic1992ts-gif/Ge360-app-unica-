# GE360 Core Stability — Step 02

## Contract

- A single process-wide, reentrant, non-blocking gate serializes manual and scheduled backup, restore (including its internal safety backup and rollback), copying/rotation of archives, and archive key/destination changes.
- A competing operation fails explicitly with a retry message rather than entering the critical section or waiting on the UI thread.
- Manual and automatic backup hold the gate through their final persistent copy. Manual restore holds it through import, restore and temporary-file cleanup. Selection of the latest archive and its copy are one protected operation.
- Interrupting the automatic worker does not release the gate; it remains held until the protected I/O returns. JobService state is managed on the main thread and stale completion cannot clear a different worker.
- A busy scheduled backup is reported as skipped, not as success. No immediate retry is introduced; the next periodic run or manual action can retry.
- No database schema, archive format, app version or signing changes.

## Scope and limitations

The manifest runs BackupActivity and BackupJobService in the same Android process. This gate is not an inter-process lock and does not freeze ordinary business-module writes, independent jobsite replicas or Data Hub sync. Cross-store snapshot/restore isolation and crash recovery are separate work. An interrupted provider may take time to return.

## Verification

Run the existing manual Build GE360 APK workflow on the step 02 branch (includes core:backup and feature:backup unit tests).
On-device: start a manual backup twice; attempt restore and copy while an automatic backup is active; stop automatic backup during slow SAF I/O; check that a competing operation is rejected, the original finishes/cleans up, and a later attempt can succeed. Also verify a restore creates its nested safety backup and rollback remains functional. Use non-production test data.
