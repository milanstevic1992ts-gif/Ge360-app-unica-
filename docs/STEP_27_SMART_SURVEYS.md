# STEP 27 — Smart Rilievi

Base STEP 26 c890e9c81e701261a05aad5ab5ae7afa2f080002; RC gate passed.

- Rilievi archive: searchable compact list, background projection and stale geometry indications, direct editor and existing binding/review/variant actions in overflow.
- Editor: add rooms and gross floor/ceiling/wall totals before optional canvas, direct room edit, wall profiles and openings still available, context entry to existing selection/review screen.
- Live draft preview with existing canonical geometry engine, precise decimal input, rejects malformed or negative measures. Empty optional values preserve existing unmeasured semantics; no height means wall surface unavailable. Incomplete profile never displayed as a complete project total. Manual-mode fallback is inherited from existing geometry model; no new net deductions inferred.
- Multiroom/single-wall selection with filtered catalogue, explicit quote and work selection, live validated total and deductions, stale preview detection and current draft/protected check. Existing transactional binding store and V2 fingerprint guard retained. Binding creates no priced line. Review and variant flows unchanged.
- No DB schema, price engine, provenance or accepted-document policy modifications. Drawing and wall editors retained. Archive loading bounded and cancelled on stop/destroy. No automatic creation of financial records.
- Unit regression tests, existing RC gate, manual checks for narrow screens, keyboard, canvas, room shapes, openings, stale measurements, quote locks, multiroom and navigation. Actual device UX and compile pending.
