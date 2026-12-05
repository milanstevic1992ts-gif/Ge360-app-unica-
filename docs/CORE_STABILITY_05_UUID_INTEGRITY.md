# GE360 Core Stability — Step 05

- Restore preflight includes retained records and omitted legacy modules, finance/job links, scanner/expense links, daily reports, sessions, assignments, personnel, global room, wall and estimate item identities, progress snapshots, and factual client timeline. Required arrays, contradictory UUID aliases, padded canonical links and ambiguous numeric client mappings are validated.
- UUID case collisions and ambiguous daily natural keys fail closed. Historical non-UUID links remain legacy and are counted rather than automatically reassigned.
- Client saves protect immutable assigned identity and reject duplicates inside a transaction without destructive migration.
- Floor plan room and wall saves validate parent ownership and avoid SQLite REPLACE deleting another record. Wall replacement uses a transaction.
- Emergency replay still uses the Step 03 bypass of strict graph preflight; local write guards may reject already-corrupt historical data, leaving the recovery marker intact.
- This is not a global relational migration: not every live write or deletion across separate databases is guarded. Existing orphans/duplicates are not silently repaired; strict import may reject old inconsistent archives. Effective graph is a conservative model of import behavior, not a byte-for-byte simulation. Test real legacy archives, normal edits, copy/duplicate plans, merge, rollback and import on Android before release.
- Fourteen new JVM regression tests added, not yet executed through Gradle. org.json test dependency added for real JSON parsing in JVM tests. No schema/version change.
