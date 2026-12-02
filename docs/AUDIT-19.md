# TwinTake — Iteration 19 Audit & Delivery

**Fix hidden Settings icon + full-app liquid-glass polish**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `f00d9be` (Iter-18) · PR **#2 (OPEN)**

> **Verification status.** No device/emulator, no SDK/Gradle here. Verified by local Kotlin compile of
> `domain/camera/gl/record`, **168** domain tests, and CI run **46914205538** (authoritative for `ui/`;
> compile-error step skipped, all tests green). Visual layout claims are **[needs device]**. Green CI ≠ done.

## Issue 1 — Settings icon hidden after adding Styles  `[fixed]`
Root cause: the top bar's right action cluster grew to **six 48dp buttons** (flash, teleprompter, timelapse,
flip, styles, settings) plus the left status badges; on typical widths the row overflowed and the **last**
icon (Settings) was pushed off-screen.
Fix:
- `HudIconButton` reduced **48→40dp** (icon 22→20dp), shrinking the cluster by ~48dp.
- TopBar badges tightened (smaller gap, removed the dropdown caret, reduced horizontal padding).
- Net top-bar width now ≈ 330–340dp, fitting ≥360dp screens with Settings fully visible.

## Issue 2 — improve the UI of the full app  `[polish]`
- Consistent **liquid-glass** language applied across: `HudPill`, `Banner`, `FormatDrawer`,
  `LensModeToggle`, Front/Back aspect pill, `RecordingStatus` (previously flat opaque surfaces).
- **Readability scrims:** soft top (110dp) and bottom (230dp) black gradients behind the HUD so controls
  stay legible over bright scenes without heavy opaque bars.
- Smaller, consistent icon targets and tighter spacing give the camera more viewfinder space.

## Tests
168 pass (unchanged — UI-only iteration). CI 46914205538 SUCCESS.

## Limitations
- No device: exact top-bar fit on very narrow (<360dp) screens, scrim strength, and glass readability are
  **[needs device]**. On <360dp the cluster could still be tight; if reported, next step is a responsive
  icon size or an overflow menu.
- Review/Settings screens unchanged this iteration (camera UI was the focus).

## Modified files
`ui/components/Hud.kt`, `ui/camera/components/TopBar.kt`, `BottomControls.kt`, `FormatDrawer.kt`,
`ui/camera/CameraScreen.kt` (scrims). Docs: `AUDIT-19.md`, `TESTING.md`, `.claude/napkin.md`, `ARCHITECTURE.md`.

## Commits & PR
Code **`f83dc16`**; CI **46914205538 → SUCCESS**. **PR #2 remains OPEN.**