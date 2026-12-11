# Research Knowledge Base — STEP 71 Smart Preventivi

2026-12-11. Baseline main d1f40e2, STEP 70 610f09e, CI 83/84 green, APK 23 green. Development only, NO APK.

## Competitive research
- [Jobber mobile quotes](https://help.getjobber.com/en/articles/quotes-in-the-jobber-app/): catalog/custom lines, automatic quantity × price; text-only rows cannot be added in mobile. [PDF options](https://help.getjobber.com/en/articles/client-document-settings/): hide quantity and unit price. Adopt immediate totals, avoid mandatory quantity for fixed-price work.
- [Houzz Pro mobile estimates](https://pro.houzz.com/pro-help/r/how-to-create-estimates-on-the-mobile-app): jobsite entry and preview. [Estimate creation](https://pro.houzz.com/pro-help/r/how-to-create-an-estimate-in-minutes): editable catalog lines. [User reviews](https://www.capterra.com/p/199689/Houzz-Pro/reviews/): reports of steep learning curve and limited mobile features. Adopt catalog + direct free line; avoid complex cost codes as default.
- [ERPNext quotation](https://docs.frappe.io/erpnext/quotation): quantity, UOM, rate and reusable defaults; useful accounting separation but too many fields for a quick jobsite entry. Adopt explicit price scope, not full ERP form.
- Interaction counts are design targets, not measured competitor benchmarks. GE360 free line from catalog is one tap, mode change one tap; fixed entry two business fields, measured four. Device timings and accessibility checks pending.

## GitHub discovery and license decisions
- [ERPNext](https://github.com/frappe/erpnext) GPL-3.0 ([package](https://github.com/frappe/erpnext/blob/develop/package.json), [releases](https://github.com/frappe/erpnext/releases), [issues](https://github.com/frappe/erpnext/issues)): active Python/JS ERP, recent quotation fixes; no code imported, server dependencies unsuitable.
- [Invoice Ninja](https://github.com/invoiceninja/invoiceninja) [Elastic License](https://github.com/invoiceninja/invoiceninja/blob/v5-stable/LICENSE), [releases](https://github.com/invoiceninja/invoiceninja/releases), [issues](https://github.com/invoiceninja/invoiceninja/issues): Laravel/source available, not permissive; no import.
- [Material Components Android](https://github.com/material-components/material-components-android), Apache-2.0, [releases](https://github.com/material-components/material-components-android/releases), [issues](https://github.com/material-components/material-components-android/issues): Android Views maintenance mode; existing GE360 dependency only, no upgrade or migration in this step.
- [Now in Android](https://github.com/android/nowinandroid), Apache-2.0, [issues](https://github.com/android/nowinandroid/issues): Kotlin/Compose, offline-first design and tests. Current GE360 estimate editor uses Views, so no Compose migration or new dependency. Use state separation as an architectural pattern.
- No external code imported. No new dependency or network permission. Full upstream security/issue triage not warranted for references only; no claim of external security certification.

## Decisions and implementation
- Explicit A corpo/A misura in quick editor, hide unit and quantity in body mode. Free line available directly from catalog. Independent transient price drafts on mode switch; never silently reinterpret a unit price. Keep existing quantities and stable IDs, existing persistence, BigDecimal-based EconomicEngine, calculation version, backup and sync fields. Existing cart duplication and guards retained. Source-linked quantities and protected accepted estimates remain guarded. Advanced editor avoids dummy quantity for body and preserves measured provenance.
- No schema migration. Legacy body/forfait semantics preserved by existing calculator. PDF, SAL, archive and sync continue consuming the established model; end-to-end verification still required.
- Tests: draft switch, legacy body, mixed estimate, optional row; CI and on-device UX audit pending at commit creation. Future: room/voice/package paths, accessibility and offline sync/device regression audit.
