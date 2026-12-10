# STEP 44 — Smart Data Entry
Base 0bec0834195062a24baddc5f74c2dd89d66ce4e8 (CI STEP 43 push + PR success).
## Implementation
- Shared GeSmartEntry: searchable explicit choice with original indices and fixed clear/missing choices, cancellation does not mutate links; advanced section remains mounted and retains inputs while collapsed.
- Agenda: searchable client/job links with identifiers and disambiguating details, quick date today/tomorrow with explicit full timestamp and local calendar, advanced disclosure. Privacy, recurrence, reminder and UUID persistence unchanged.
- Cantieri: searchable client selector, original missing-client link guard maintained, explicit reuse of client address only when field blank. A blank address remains blank on save instead of implicit address substitution. Existing title/type/status/date/note validation and persistence unchanged.
- Clienti: essential name/surname/phone/address; secondary fields including email, notes, relationship, temperature and pulse collapsed, existing data retained. Duplicate guard retained; pulse out of range shows error rather than silent clamp; save failure leaves editor open.
- No new storage, preferences or schema; no automatic changes to economics, sync, backup, Jarvis. Draft inputs remain in the open form only, not across process death. Voice, durable draft recovery and economic entry migration are intentionally deferred, not represented as implemented.
## Verification
Unit tests for search, duplicates, explicit address suggestion, local date DST, pulse validation. Extend tests-only CI branch, no APK. Device tests needed: narrow screen, large font, keyboard, rotate, duplicate names, missing links, cancel, save/reopen, hidden fields, notification and private scope. Full personnel/expense migration in subsequent steps.
