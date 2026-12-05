# GE360 Core Stability — Step 04

## Policy and compatibility

- New working backups (encrypted or not) live in app-private files storage. Legacy external app-specific backups remain visible and subject to existing ten-copy rotation; no automatic migration or bulk deletion.
- Local-only ZIP remains available before encryption activation to avoid silently disabling all backups. Export to SAF phone/Drive requires an authenticated encrypted envelope and the current locally wrapped password. Old plaintext archives are still importable but cannot be exported by GE360. Old ciphertext with a different password remains importable using its original password; manual copying through this API requires the active credential.
- Existing GE360ENC header and AES-256-GCM format stay compatible. New PBKDF2-HMAC-SHA256 archives use 600000 iterations; older 310000 remain readable. Explicit cipher.doFinal authenticates the tag, file sync precedes publication, and the decrypted hash must match the verified ZIP before publishing a new encrypted archive.
- Wrapped password envelopes gain versioned AAD bound to their Keystore alias; legacy wraps still readable. New key is proven before committing preferences. Old aliases are retained conservatively; no cleanup of a potentially referenced alias on ambiguous commit.
- Credential metadata present but incomplete is treated as encryption enabled; no downgrade to plaintext. Repair with a different password is refused when the old credential remains readable.
- No immutable String conversion of entered or unwrapped passphrases in changed paths; temporary arrays wiped best effort. Backup screen and password dialogs FLAG_SECURE, password inputs excluded from view state/autofill, encryption setup on worker.

## Limits

Local-only ZIP is not cryptographic protection; activate password and create an external encrypted backup. Existing external copies are not re-encrypted automatically. Jobsite replica files, business databases, logs and other feature exports are outside the archive policy; do not confuse Drive backup encryption with all Drive content encryption. Android Keystore availability/hardware backing depends on device; unattended backup does not require user authentication. Old aliases remain until a safe cleanup policy is designed. AES-GCM provider may buffer large decrypted archives in memory; test maximum real backup sizes. File deletion/array wiping cannot guarantee forensic erasure. Additional crypto passes cost time; verify on device before release.

## Validation

Eight new JVM JUnit cases (including export status) plus existing V8 tests; compile and run manual Android workflow and test Keystore loss, correct/wrong repair password, legacy wraps, failed credential commit, archive corruption/truncation, low storage, large photo backups, external export block, old restore, and Step 03 recovery. No database or archive schema change.
