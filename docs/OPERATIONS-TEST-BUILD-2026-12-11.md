# GE360 Operations Intelligence — test candidate

Operator requested main integration and an APK for hands-on testing on 2026-12-11.
Base: STEP 70 610f09e92b984939f5eb105c69619a83608f40bf.
Prior main preserved at ed8aa38f084535555df8283a06d4dfab7ca08b4e in backup/main-before-operations-test-2026-12-11.
CI #83 success; CI #84 checked separately. Debug 0.21.26 (2127), not production approval.
The explicitly marked main commit triggers the existing Build GE360 APK workflow. Full regression gate precedes assembleDebug. Package identity, version, ZIP integrity and signing checked before publishing the artifact. No weakening of NO APK workflows for development branches.
Before installing on a device with business data: export and verify an encrypted backup; do not uninstall the existing app to bypass a signing mismatch. Test on a spare device if possible. No automatic server synchronization during initial smoke tests. Real backup recovery and ULTRON verification remain pending.

## Build #22 correction
596 JVM tests / 16 modules succeeded. Three historical static checks pinned the old version 2126 / 0.21.25, rejecting the intentional version increase. Replace only the frozen equality checks with minimum-compatible version checks, retain every functional/security assertion. Exact APK version/signature remains checked by check_rc_apk.sh. Retry on main, no APK published until the new gate is green.
