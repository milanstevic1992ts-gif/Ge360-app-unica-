# GE360 Core Stability — Step 10

## Scope
Incremental SQLite consolidation; no schema version changes or migration to Room. Core preserving helper uses application context, explicit forward migration contract, rejects downgrade/unknown upgrades and throws on corruption instead of requesting the default file deletion. It cannot repair corrupt storage; UI may still report database-open failure. Preserve files for recovery, do not delete/recreate automatically.

## Changes
- SQLite atomicWrite uses beginTransaction/setTransactionSuccessful/endTransaction; nested transactions remain Android-native and fail as a unit. Check-and-insert timers serialized across connections, repeated stop returns already closed session; daily assignments/reports read and save in one transaction. Historical duplicates not removed.
- Jobsite code allocation and insert/update in one transaction; deletion reads target inside same transaction. Jobsite and finance updates verify existing identity and affected row count. Floorplan save verifies local identity; replaceWalls recomputes quantities before commit. Entire floorplan import (including destructive replace and binding import) covered by one SQLite transaction; malformed rows throw instead of skipping.
- Estimate v5→v6 migration compares old and new rows in both directions before dropping old table inside framework upgrade transaction. No new migration, no schema bump.
- Four transaction lifecycle unit tests. Actual Android nested transaction, SQLite migration, concurrency, device corruption, and legacy archives need verification before merge. Transactions cover only each database; no global multi-store atomicity, no blanket WAL/foreign-key activation, no automatic repair of old records. Daily labor rates still use legacy prefs, cross-storage atomicity requires separate migration. Models mutated in memory may need reload after failed DB operation.

Seventeen SQLite Store classes in eleven feature modules now use the preserving helper. Six formerly empty upgrade overrides removed (MaterialInventory, MaterialCalculation, Tools, JobsiteArchive, Gallery, Template); unsupported upgrades no longer silently succeed. Existing migration SQL retained, except verified v5→v6 copy in EstimateStore. No foreign-key, WAL, or journaling-mode changes imposed globally.
