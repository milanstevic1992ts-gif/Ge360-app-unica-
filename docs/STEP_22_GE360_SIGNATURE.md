# GE360 Signature — STEP 22

Base: STEP 21.1 (98f6b7e04ccc7e9b4b9fa8f0c86d7b1df15156eb). Main untouched.

## Design contract

- Retain the existing brand and paired light/night palette; no fixed colors in new native UI.
- Use GeSpace / GeType / GeRadius / GeTouch, with 48dp minimum touch target and 54dp for comfortable actions.
- One shared header, action tile, work row and responsive tile grid; reuse existing form, surface and button components.
- Keep primary work visible; secondary functions accessible, no feature removal. No fake gradients/blur and no extra dependencies.
- Wrap content at larger font scales; narrow screens use single-column action tiles. Screen-reader labels for distinct actions.
- Preserve all stores, calculations, navigation destinations and existing safety controls.
- Correct STEP 21.1 static restyling failure: replace hardcoded black fallback with Ge360Brand.Background. Do not waive verify-restyling.sh.
- Apply first to Oggi, main module landing screens and quick estimates; legacy detailed screens will migrate progressively, not a whole-app redesign in one commit.

## Acceptance

Automated: RC gate including palette parity and contrast regression, existing contracts and JVM tests, debug build, emulator startup/smoke. Manual: 320/360/412dp, landscape, large font, TalkBack, light and night, keyboard, 30+ estimate items, navigation back/cancel, one-handed use. No device approval or visual screenshot is claimed. Next: STEP 23 direct navigation (separate change).
