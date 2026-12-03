# Orientation — portrait-locked (Iteration 25 revision)

**Status: auto-rotation REMOVED by request.** After on-device testing the user rejected the auto-rotation
behavior, so the camera UI is now **locked to portrait**. The Iteration-25 per-icon rotation and the
Iteration-24 landscape reflow are both gone. This document records what was removed and what is kept.

## What was removed
- **Per-control icon rotation** (Iteration 25 P2): `domain/UiOrientation.kt` + its tests, the
  `LocalIconRotation` CompositionLocal, and the animated `HudIconButton` glyph rotation. Icons no longer spin.
- **Landscape reflow** (Iteration 24): `LandscapeCameraHud`, `LandscapeModeChips`, `LandscapeLensChips`, and the
  `isLandscape` branches in `CameraScreen`. The side-rail landscape layout no longer appears.
- **Gravity auto-rotation sensing**: the `OrientationEventListener` and the inert `CameraUiState.quarterTurns`
  field. The UI no longer reacts to physically turning the phone.
- **Manifest**: `android:screenOrientation` changed from `fullSensor` to `portrait`. The activity never rotates.

## What is kept (and why)
- **Upright preview / recordings**: the display rotation remains the single upright reference. With the portrait
  lock it is always 0, so the preview and both encoders stay upright in portrait. This is essential — removing it
  would leave sideways images.
- **`rotationOffset` calibration** (Settings → "Preview & video rotation", Auto/90/180/270): still needed for HALs
  that bake sensor rotation into the SurfaceTexture transform, so the portrait image is upright on every device.
- **Horizon Lock** (Priority 1): unaffected. It uses `gyro.quarterTurns` (display-referenced, 0 when locked) and
  works in portrait.
- **`domain/Orientation.kt`** upright/baked-ST math and **`domain/UiLayout.clampWindowOrigin`** (PiP window clamp)
  remain; they are pure utilities, not auto-rotation. (`UiLayout.decide` is retained as a tested utility but no
  longer drives the camera layout.)

## Result
The camera is a **portrait-only** experience: turning the phone does not rotate the UI, the controls, or the
layout. Preview, photos, and recordings stay upright in portrait, and the per-device rotation offset still
corrects HAL-specific sideways images. No camera restart is involved (there is no rotation to react to).

## Verification [needs device]
Confirm on the CPH2731: the UI stays portrait in all physical orientations; preview/photos/video are upright;
the rotationOffset calibration still corrects a sideways HAL; Horizon Lock still levels in portrait; PiP/Split
and the guide map still lay out correctly in the portrait window.
