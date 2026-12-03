# Orientation-aware UI — technical design (Iteration 25, Priority 2)

**Status:** orientation separation + hysteresis + adaptive layout **[implemented+tested]** (Iteration 24,
unit-tested); per-control icon rotation **[implemented, needs device]** (compiled on CI; the visual rotation
direction and full coverage to be confirmed on the CPH2731). No device verification is claimed yet.

## Five separate orientation concepts
TwinTake deliberately keeps these independent so rotating the phone never corrupts the preview, the recording,
or the controls:

| Concept | Source | Where it lives |
|---|---|---|
| **Physical device** | `OrientationEventListener` gravity angle → `Orientation.quarterTurnsStable` (hysteresis) | `CameraUiState.quarterTurns` |
| **Sensor** | fixed `SENSOR_ORIENTATION` per lens | `CameraEngine` / `PhotoConfig.sensorOrientation` |
| **Preview** | display rotation + sensor → upright shader rotation (WYSIWYG) | `Orientation.appliedRotation`, `RenderThread` |
| **UI layout** | actual window width/height → `UiLayout.decide` (portrait vs side rails) | `CameraScreen` |
| **Recorded video** | encoder dimensions + upright crop, locked at record start | `RenderThread` encoders |

The display rotation is the single source for upright; it is **not** added on top of the gravity bucket (that
would double-rotate — the Iteration 24 fix). The preview surfaces are persistent and repositioned by the
measured stage, so an orientation change never recreates them or restarts the camera.

## What Iteration 24 already shipped (reused, not rewritten)
- **Adaptive layout** (`UiLayout.decide`): portrait keeps top-bar · preview · bottom-controls; landscape uses
  left/right **rails** around a maximized preview; tablets/foldables get expanded rails. Driven by real window
  dimensions, not a boolean or device model — both landscape directions work identically.
- **Hysteresis** (`Orientation.quarterTurnsStable`): the bucket only switches once the angle is ≥10° into the
  neighbouring bucket, so jitter near 45° cannot flicker the UI/preview between uprights.
- **State preservation**: orientation changes only reposition; manual/zoom/focus/exposure/recording state and
  the camera session are untouched (no restarts).

## What Priority 2 adds: per-control icon rotation
The layout reflows, **and each control glyph rotates individually** to stay readable as the device turns — the
whole UI is never rotated as one block (the brief's explicit requirement).

- **`domain/UiOrientation.kt`** [implemented+tested]: `iconRotationDeg(quarterTurns)` maps the stabilized device
  bucket to a glyph angle (0→0°, 3→90°, 2→180°, 1→270° — the device's clockwise rotation, so a glyph turns
  *with* the device to face its top). `shortestDelta` gives the −180..180 wrap-aware step so animation never
  spins the long way (270°→0° animates +90°). `isLandscapeBucket` distinguishes the two landscape directions.
- **`LocalIconRotation` CompositionLocal** (`ui/components/Hud.kt`): provided once at the `CameraScreen` root
  from `state.quarterTurns`. The reusable `HudIconButton` reads it and animates the **glyph only** (the 40dp
  click target stays fixed) via `animateFloatAsState(tween(220))` + `graphicsLayer { rotationZ }`, accumulating
  a continuous angle through `shortestDelta` for smooth, short-path transitions. Because every HUD button is a
  `HudIconButton`, the top bar, both landscape rails, and the bottom controls all rotate consistently from one
  provider — no per-call-site threading, no whole-UI rotation.

## Smooth transitions, no flicker
- Hysteresis (10°) prevents boundary jitter from flipping buckets.
- The 220 ms tween animates each glyph; the shortest-path accumulation avoids 270° spins at the wrap.
- Layout reflow (portrait↔rails) is driven by measured window size; the persistent preview never blacks out.

## Honest limitations / device verification [needs device]
- The rotation **sign/direction** is a visual convention to confirm on the CPH2731 in portrait, landscape-left,
  landscape-right, and upside-down; the mechanism (individual animated glyphs, fixed click targets, no
  whole-UI rotation) is fixed and tested as pure logic.
- Non-`HudIconButton` glyphs (e.g. some pill/label icons) are not yet rotated; coverage can be extended by
  reading the same `LocalIconRotation`. Text labels remain horizontal by design (rotating prose hurts legibility).
- Capture orientation screenshots in all four orientations and verify: icons readable, layout correct, preview
  upright, recording orientation correct, and no state loss / camera restart during rotation or while recording.

## Test plan (CPH2731) — all [needs device]
Rotate slowly and quickly through all four uprights near boundaries (hysteresis), while recording, while a
manual drawer is open, and during a photo burst; confirm no flicker, smooth glyph rotation, preserved
manual/zoom/focus/exposure state, no camera restart, and correct recorded-video orientation. Record screenshots
and any sign correction in AUDIT-25.md.
