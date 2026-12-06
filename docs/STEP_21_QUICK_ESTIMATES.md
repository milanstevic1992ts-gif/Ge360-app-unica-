# STEP 21 — Lavorazioni rapide

Base: audit/ge360-final-audit, commit 1ad1862c6783531dc7deda4eea6752f6b00e1773. No database migration or changes to protected estimate policies.

- Search and category filter across the active price list and standard catalog; recent entries first.
- Add with quantity, unit price and live line total; manual work and technical details remain available.
- Measured lines use the existing protected editor. Existing estimate revisions and economic calculation versions remain checked by the store.
- Work on copies; cancel without inserting empty lines. Explicit confirmation before removal.
- Existing fixed and percentage adjustments are preserved unless the user edits them.
- Header details collapsed by default; advanced guided and multi-select catalog tools remain available.

Acceptance checks: add priced/unpriced work, cancel picker and editor, edit decimal comma, body price, optional lines, protected and measured estimates, fixed discounts, stale revision, rotate/reopen, small screen, save/reopen and compare totals. Run RC gate and manual Android UX acceptance before distribution. Speech input, PDF-specific export and dedicated persistent favorites are not part of this patch.

## STEP 21.1 — Visual refinement

Full-screen work editor and catalog, theme-aware surfaces, weighted scrolling list, fixed bottom total and primary actions, compact work cards with explicit overflow actions, search/filters and repeat-add flow, empty states, numeric keypad and adaptive amount layout, confirmation on leaving unsaved changes. No new database or economic logic. Review on small and large screens, landscape, large text, light/dark theme, keyboard open, TalkBack, 30+ rows, and cancellation. Rotation/process death of an unsaved dialog remains a manual acceptance concern; no automatic recovery is claimed. Native screenshots and device testing are still required.
