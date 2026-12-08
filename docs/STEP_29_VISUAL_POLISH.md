# STEP 29 — Visual Polish

Base STEP 28 727ea8fbbefc21777e5f0a8891f2566e3357fff2; RC gate passed.

- Shared native card/button ripple; disabled buttons use separate semantic colors; input focus gets a visible accent outline, no custom gesture listeners.
- Compact headers stack at narrow width or enlarged text, responsive tiles follow shared policy; selected filters keep pill shape, search/filter container heights can grow, button minimum touch size 48dp. Tile accessibility suppresses duplicate descriptive descendants.
- Bottom bar grows for large text, labels use shared caption scale, decorative children do not repeat accessibility announcement, semantic selected fill and native ripple. A 140ms fade only on explicit shell destination changes when Android animations enabled, never startup/restore/recovery. Existing native Activity transitions and quick-add position unchanged.
- Complete dashboard HomeFragment migrates all hard-coded Kotlin colors to day/night tokens; its entry remains secondary, no changes to economic formulas or reads. Metric pairs stack at narrow width or large font, KPI cards have flexible height, no forced two-line subtitle. Dashboard removed from legacy hardcoded-color allowance.
- Expanded palette regression covers semantic status surfaces and text. Pure policy tests cover responsive widths, text scale, motion disabled. Existing RC gate runs full test/build/emulator smoke.
- No new dependencies, storage/schema changes, business logic or backend changes. Native surfaces rather than blur-heavy effects. Existing legacy screens outside these shared components remain for subsequent audit; no claim of pixel-perfect layout on all phones. Device validation required at 320/360/411dp, 1x/1.3x/2x font, light/night, TalkBack, animations disabled, screen rotation, keyboard and scroll. FAB overlap and feature Activity transitions not redesigned.
