# GE360 Core Stability — Step 03

The previous compensating rollback only ran from a live exception handler. It could not recover a process killed during a multi-store import.

- A verified copy of the full safety backup is published in private persistent files storage before restore mutations; its SHA-256 filename is the pending marker. It is not in the ten-copy rotation or the cache scratch cleanup. Encrypted backups stay encrypted.
- Restore aborts before mutations if safety media referenced by the source cannot be read, or photographs cannot be recovered into the configured gallery.
- Incoming optional module absence is distinguished from a read failure. Rollback is attempted after the destination store scope exits.
- Successful restore or verified replay of the safety archive removes the marker. Failure leaves it intact. On next launcher startup the main screen routes to a dedicated recovery screen, with local key or explicit password; there is no silent automatic destructive replay.
- Ordinary backups are blocked while a marker exists. Data Hub push, jobsite persistence and jobsite replica share the operation gate and refuse pending recovery.
- No app version, database schema, archive format or signing changes.

Limitations: compensating recovery, not an ACID transaction. Logical imports can normalize metadata/paths and external SAF writes can leave orphan files; full bit-for-bit restoration is not guaranteed. The gate does not protect all business-module writers or all Android notification/deep-link entry points. File contents and the parent/recovery directories are explicitly synced on Android; publication is atomic, but sudden-power-loss durability still depends on the device/filesystem. Only abandoned staging files are reclaimed at cold startup. The private safety copy needs additional free space. A crash before successful journal publication causes no restore mutation; a crash before marker removal may conservatively replay the previous state. If the journal is damaged, do not delete it or proceed with ordinary use; preserve copies and investigate.

Tests: six JVM JUnit cases cover persistent marker, checksum corruption, failed publication, second-restore rejection stale staging and failed directory sync after publication. Run manual Build GE360 APK on this branch, then device tests with non-production data: kill process between module imports, kill during rollback, retry recovery with key loss, reject incomplete safety media, ensure pending blocks sync and scheduled backups, verify all records and PDF/photo files after recovery. No Android execution is claimed here.
