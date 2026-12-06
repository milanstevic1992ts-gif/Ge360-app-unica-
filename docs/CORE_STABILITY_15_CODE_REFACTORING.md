# GE360 Core Stability — Step 15

Conservative extraction only, based on Step 14. Public store APIs and model package names unchanged. Kotlin quote calculation functions preserve JVM facade EstimateStoreKt. No schema version, SQL body, migration order, JSON field/default, money rule, backup path or recovery sequencing change intended.

## Boundaries
- Preventivi: EstimateModels, EstimateCalculations, EstimateJsonCodec, EstimateSqlSchema, EstimateDocumentFormatter. Store retains transaction/identity/history ownership, activity retains UI and intent handling.
- Giornata: DailyModels, DailyJsonCodec. Historical rate fallback unchanged.
- Magazzino: InventoryModels, InventoryJsonCodec. Stored value, request/reversal and expense links unchanged.
- Backup: BackupRestorePreflight isolates validation before mutation; BackupClientIdRemapper consolidates identical numeric-ID remapping logic without changing UUIDs. Coordinator retains restore journal, operation gate, mutation sequence and rollback. Existing optional-module behavior retained, not a new security fix.

## Verification
Ten extracted source blocks and seven SQL routines compared against Step 14 (only visibility declarations normalized); all matched. Fourteen regression JUnit cases added for quote, daily, inventory and client remapping; org.json JVM test dependency added to Preventivi and Giornata. These tests are not claimed executed until Gradle or an equivalent harness is actually run. Android compilation and real restore tests pending. Some large classes and duplicate local helper functions remain; gradual decomposition rather than full rewrite.

No merge or release; preserve main, backend and version APK.
