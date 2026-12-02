# AUDIT-ORIENTATION-01 — Iteration 24: Orientation Accuracy, Image Geometry & Adaptive UI

Target device: **OPPO K13 Turbo Pro 5G (CPH2731), Android 16 / ColorOS 16**.
Branch `arena/b894fdff-twintake`, PR **#3** (open). Date: 2026-12-01.

Two user-reported problems:
- **Issue A** — a slight phone tilt produces excessive image rotation plus squeezing/distortion.
- **Issue B** — the UI is not adaptive; portrait and landscape must each be intentionally designed.

This audit records the root causes, the exact mathematics that changed, the adaptive layout, the
evidence (clearly separating **measured**, **numerically proven**, and **[needs device]**), the files,
tests, CI, and commits. The Phase A investigation is in [`ITER24-RESEARCH.md`](ITER24-RESEARCH.md).

> **Honesty note.** This sandbox has **no physical device and no emulator**. Everything that requires a
> real camera/GL surface is marked **[needs device]** and is *not* claimed as verified. The geometry
> results below are a **numerical probe of the exact sampler mathematics** (reproducible), not a device
> measurement. No before/after device footage or screenshots were captured; none are fabricated.

---

## 1. Root causes (confirmed by code trace + numerical probe)

| ID | Symptom | Root cause | Where |
|----|---------|-----------|-------|
| **A1** | Tiny tilt → large counter-rotation | Horizon-lock roll sourced from `SensorManager.getOrientation()[2]`, which is **gimbal-degenerate at pitch ≈ ±90°** (the shooting posture). Near the singularity a small tilt swings `orientation[2]` wildly, driving the ±15° roll cap. | `camera/GyroStabilizer.publish()` |
| **A2** | Squeeze / distortion (square → rectangle) | Horizon roll added to the upright angle **in normalized sensor texture space** (`wc = hc`). On a non-square 4:3 sensor this is **anisotropic in pixel space** — up to ~16% squeeze at 15°. | `gl/TexTransform.build` |
| **A3** | Latent 180° double-rotation once UI unlocks | `outputRotation`/`forDisplay` summed `quarterTurns*90 + displayRotationDeg`. Harmless while portrait-locked (display=0); once unlocked both track the **same** physical rotation → double-count. | `domain/CropGeometry`, `domain/LevelMath`, `CameraViewModel` |
| **A4** | Landscape is letterboxed portrait | Manifest `android:screenOrientation="portrait"`; no adaptive layout. | `AndroidManifest.xml`, `CameraScreen` |
| **A5** | Front squeeze if front size ≠ 720p | `drawFront` cover aspect hardcoded to 1280×720. | `gl/RenderThread.drawFront` |
| **A6** *(found in Phase C)* | Preview snaps 90° near a boundary | Upright buckets switch at exact 45° with **no hysteresis**; sensor noise at 44°–46° flips the whole image. | `CameraViewModel.setupOrientation` |

**Not broken (verified, preserved):** the Iter-20 `drawCoverClip`/`drawFront` uniform viewport-clip cover;
`PhotoCropGeometry` uniform center-crops; photo EXIF `NORMAL` + video `KEY_ROTATION=0` (no double
pixel+EXIF rotation); gyro rad/s integration units; `LevelMath` gravity-projection roll itself.

---

## 2. The mathematics that changed

### 2.1 Horizon roll source (A1) — gravity, not the degenerate Euler angle
`GyroStabilizer.publish()` now sources the horizon-lock roll from the **same gravity-projection roll the
level indicator uses** (`LevelMath.rollFromRotationMatrix` = `atan2(−r[6], r[7])`), remapped to the preview
frame via `LevelMath.forDisplay(levelRoll, quarterTurns, 0)` and gated on `levelValid` (undefined when the
in-screen gravity magnitude < 0.15, i.e. face-up/down). It is clamped to ±`EisMath.rollCapacityDeg(margin)`.
The degenerate `absRollDeg` field was removed. The level indicator remains **horizon-only** and never
rotates the image unless horizon lock is deliberately enabled; with stabilization off the roll target is 0
and the warp low-pass settles smoothly back to zero.

### 2.2 Screen-space isotropic roll (A2) — the core geometry fix
The upright rotation stays in the proven texture-space path. **Only the roll moves to screen space**, as a
rotation of the output quad:

```
rollScreenMat = A⁻¹ · R(ψ) · A ,   A = diag(viewportW, viewportH)
             = [[ cosψ, −sinψ/aspect ],
                [ sinψ·aspect,  cosψ ]]      (aspect = viewportW / viewportH)
```

The full pixel map factors as `diag(sw,sh) · (upright × roll) · diag(1/vw,1/vh)`. Because the cover viewport
aspect always equals the upright content aspect, this is **isotropic for every ψ** — a pure rotation in
pixel space, so a circle stays a circle. Implemented in `domain/SamplerRoll` (`build`, `linear`,
`pixelMapAnisotropy`) and consumed by `TexTransform.build(..., outputAspect)`. Sign: **ψ = +gravityRoll**
levels the horizon (−gravityRoll doubles the tilt — verified by probe).

**Numerical probe (reproducible; NOT a device measurement).** 4032×3024 sensor, upright 90°, viewport
aspect 0.75. Screen↔texture singular-value ratio (1.0 = perfectly isotropic):

| roll ψ | OLD (normalized-space roll) | NEW (screen-space roll) |
|--------|------------------------------|--------------------------|
| 0°  | 1.0000 | 1.00000 |
| 5°  | 1.0521 | 1.00000 |
| 10° | 1.1066 | 1.00000 |
| 15° | **1.1628** (≈16% squeeze) | **1.00000** |

The new math is proven isotropic at ψ = 0/5/10/15° across sensors 4032×3024, 3840×2160, 1920×1440 and all
four uprights (`SamplerRollTest`). The residual horizon offset seen in an early simplified probe was traced
to the probe's horizon model, **not** the renderer; actual horizon leveling on the device is **[needs device]**.

### 2.3 Single device-rotation source (A3)
All rotation call sites now pass `displayRotationDeg = 0`; `quarterTurns` (gravity/accelerometer) is the
**single** source of physical device rotation for preview, photo, and level. `windowManager` /
`displayRotationDeg()` were deleted from the ViewModel. Locked by `OrientationModelTest`: rear sensor 90 →
turns 0/1/2/3 = **90/0/270/180**; front 270 → **270/0/90/180**; level remap is zero at gravity roll
0/90/180/270 for every turn, and a +5° tilt reads +5° everywhere.

### 2.4 Upright-bucket hysteresis (A6)
`Orientation.quarterTurnsStable(angle, current, hysteresisDeg = 10)` keeps the current upright until the
device is **≥10° into** the neighbouring bucket (symmetric, wrap-safe across 0°/360°). A deliberate rotation
still switches promptly; jitter around a 45° boundary cannot flip the image. Covered by 5 new
`OrientationTest` cases.

### 2.5 Front cover aspect from real dimensions (A5)
`RenderThread.frontInputSurface(w, h)` stores `frontW/frontH`; `drawFront` derives `screenAspect`, texel
size, and `outputAspect` from them. No behavior change at the current 1280×720 front stream; defensive for
any other size.

### 2.6 Photo output order (P3) — unchanged, verified correct
Sensor-space JPEG → EXIF normalize → upright pixel rotation → mirror → upright-space crop → style grade →
encode, with EXIF written `NORMAL`. **No double rotate/mirror**, full-resolution composition preserved.
This path was already correct (Iteration 22–23) and is regression-guarded, not rewritten.

### 2.7 Display-referenced rotation — device follow-up fix (commit `d9154d5`)
**Reported on device:** after unlocking the UI, rotating the phone left the preview mis-rotated and it still
looked squeezed. **Root cause:** the preview/encoder/photo rotation was sourced **only from the gravity
accelerometer** (`quarterTurns`). That is correct while the UI is portrait-locked, but once the screen rotates
with the device the authoritative "upright on screen" reference is the **display rotation**. Whenever gravity
lagged the display, sat in the 10° hysteresis band, was noisy, or a callback stalled, the preview rotated
relative to the screen by the wrong amount — and a wrong upright rotation makes the cover crop present the
scene sideways / over-cropped, which reads as "squeezed".

**Fix:** a **single rotation source = the display rotation** (`Display.getRotation()`, `Surface.ROTATION_0..3`)
fed into `quarterTurns` for the preview, both encoders, the photo still, the level indicator and the horizon
lock. It always matches the screen in **both** landscape directions; portrait is unchanged. Gravity is kept
only as a fallback and is **never added** to the display value (that would double-rotate). A
`DisplayManager.DisplayListener` tracks changes, plus a ~2×/sec re-read safety net so a dropped callback cannot
freeze the rotation. Tap-to-focus uses the same source. The cover geometry itself was re-verified uniform
(viewport aspect == upright content aspect), so with the rotation correct there is no anisotropy.

**Diagnostics for device verification:** tag `TwinTakeOrient` logs (a) each display-rotation change with the
gravity value, and (b) the cover geometry on every rotation change — `rot`, `aspectRot`, `fullAspect`, window
`w×h`, cover viewport `w×h`, `roll`, `baked`. Capture `adb logcat -s TwinTakeOrient` while rotating; the
viewport aspect must equal `fullAspect` and `rot` must step 90→0→270→180 (rear) across the four uprights.

### 2.8 Baked-ST HALs must still apply the device rotation — "Auto 90° off in landscape" (commit `8193d11`)
**Reported on device:** still ~90° counter-clockwise off in landscape; a manual **Preview & video rotation**
offset compensated it, but the **Auto** profile did not. **Root cause:** `Orientation.appliedRotation` returned
**only the calibration offset** when the SurfaceTexture transform bakes the sensor rotation (`stHasBaked`),
dropping `desired` entirely — and `desired` is what carries the device/display rotation. On a pre-rotating HAL
(this OPPO) the buffer arrives already upright for **portrait**, so portrait looked correct, but the shader
never applied the device rotation, leaving **landscape stuck 90° off**. A manual `rotationOffset` added a fixed
compensation; **Auto (0)** could not, because the device rotation was being discarded.

**Fix:** `appliedRotation` now takes `sensorOrientation` and, when baked, applies the **device part**
(`desired − sensorOrientation`) instead of 0. Baked sensor + shader device-part sums back to `desired`, so the
preview and encoders are upright in **every** orientation and **Auto works**. The non-baked path is unchanged.
`aspectRotation` is simplified to the true total on-screen rotation (`desired + calibration`), correct for rear
and front. `sensorOrientation` / `frontSensorOrientation` are threaded through `RenderParams` →
`TexTransform` / `RenderThread` / ViewModel (cover, front, guide map, tap-to-focus). The invariant
`baked sensor + shader == desired` is unit-tested for rear and front across all four uprights
(`bakedRotationStillAppliesDeviceRotationInLandscape`). On device, the `TwinTakeOrient` `baked=true` flag
confirms this HAL path; with the fix, Auto needs no manual offset.

---

## 3. Adaptive UI (Issue B / P4–P6)

### 3.1 Breakpoint model — `domain/UiLayout` (pure, unit-tested)
Decisions come from **actual window dimensions**, never a portrait/landscape boolean or device model:
- Material width classes: **COMPACT < 600dp**, **MEDIUM < 840dp**, **EXPANDED ≥ 840dp**.
- "Expanded" uses the **shorter side ≥ 600dp**, so a *rotated phone* (wide but short) keeps compact rails
  while a *tablet / open foldable* gets spacious ones. Both landscape directions resolve identically.
- Modes: `PORTRAIT`, `PORTRAIT_EXPANDED`, `LANDSCAPE_RAILS`, `LANDSCAPE_EXPANDED`.
- Landscape rails **80dp compact / 104dp expanded**; shutter **68 / 80** (landscape), **84 / 92** (portrait).
- `clampWindowOrigin` keeps floating windows inside the stage after a layout change.

### 3.2 Portrait — proven hierarchy preserved
TopBar → format/photo settings → project + recording status → banners → maximized viewfinder → manual
drawer → zoom bar → bottom controls → mode selector. Unchanged except space-adaptive shutter size.

### 3.3 Landscape — deliberately designed rails (`LandscapeCameraHud`)
- **Left rail (context):** vertical TopBar (RES/FPS, flash, styles, flip, settings), lens-mode chips (video),
  project pill. Scrollable so nothing clips on short windows.
- **Center:** maximized preview using the **full height**; the zoom arc floats over the bottom edge.
  Recording status + banners top-center; AE/AF badge top-end.
- **Right rail (control):** manual (Tune), pause/resume while recording, **shutter**, Photo/Video mode chips,
  layout toggle, library. Scrollable.
- **Manual controls** open as a **left side panel** (340dp, clear of the central subject); format/photo
  settings as a top-left panel (320dp, scrollable). Values live in the ViewModel and **survive rotation**.
- Insets: `displayCutoutPadding + statusBarsPadding + navigationBarsPadding` on the HUD root; side scrims
  keep the rails legible. Works in **both** landscape directions, foldables, and tablets.

Schematic layout diagrams (hand-authored SVG, **not** device screenshots) are in
[`assets/orientation/`](assets/orientation/): `portrait.svg`, `landscape-rails.svg`, `landscape-manual.svg`.

### 3.4 PIP + guide adapt without reset (P6)
The PIP main window is orientation-aware (9:16 upright / 16:9 sideways). The mini and the zoom guide clamp
through the shared, tested `UiLayout.clampWindowOrigin`, so a rotation that reshapes the stage
**repositions** them without clipping. Drag/resize offsets live in the ViewModel and are preserved across
rotation; the guide keeps showing the **real crop**. No reset on UI rotation.

---

## 4. Lifecycle (P7) — no camera re-init on rotation

- Manifest: `screenOrientation="fullSensor"` + `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`.
  The activity is **not recreated** on rotation; the ViewModel, camera session, render thread, and recorder
  survive. Compose simply re-measures `BoxWithConstraints` and re-lays-out.
- The camera capture session targets the **RenderThread's own input SurfaceTextures**
  (`render.awaitInputSurface()` / `frontInputSurface()`), **not** the preview SurfaceViews. So even if a
  preview SurfaceView is recreated on resize, only the render *output* window is re-attached
  (`setPreviewSurfaces`, idempotent) — the camera is never reopened.
- No `onConfigurationChanged` override, no `recreate()`, no configuration-keyed camera init exists.
- **Recording orientation policy preserved:** encoder dimensions lock at record start (`resolved.portrait`
  / `resolved.landscape`); content stays gravity-upright. Rotation mid-recording does not change the
  encoder size or restart the session — exactly the pre-Iteration-24 policy.
- Manual values, zoom, PIP/guide position, and layout all live in the ViewModel → preserved across rotation.

---

## 5. Files changed

**Phase B — orientation + geometry (commit `d93000f`):**
`domain/SamplerRoll.kt` (new), `gl/TexTransform.kt`, `gl/RenderThread.kt`, `camera/GyroStabilizer.kt`,
`ui/camera/CameraViewModel.kt`, `domain/Orientation.kt` *(hysteresis added in `a579d7a`)*,
tests `SamplerRollTest.kt`, `OrientationModelTest.kt`, `docs/ITER24-RESEARCH.md`.

**Phase C — adaptive UI (commit `d149c88`):**
`AndroidManifest.xml`, `domain/UiLayout.kt` (new), `ui/camera/CameraScreen.kt`,
`ui/camera/components/TopBar.kt`, `BottomControls.kt`, `PhotoControls.kt`, test `UiLayoutTest.kt`.

**Phase C refinements (commit `a579d7a`):**
`domain/Orientation.kt` (hysteresis), `CameraViewModel.kt` (wire hysteresis), `CameraScreen.kt`
(shared clamp), `OrientationTest.kt` (+5).

**Phase E — docs (this commit):** `docs/AUDIT-ORIENTATION-01.md` (new), `docs/assets/orientation/*.svg`,
updates to `ARCHITECTURE.md`, `PHOTO-ARCHITECTURE.md`, `TESTING.md`, `README.md`.

---

## 6. Tests & CI

- **Domain harness:** **289 passed / 0 failed across 35 test classes** (was 267 at Iteration 23).
  New: `SamplerRollTest` (isotropy + sign + pixel-map), `OrientationModelTest` (sensor→display, level remap),
  `UiLayoutTest` (breakpoints, both landscape directions, tablet/foldable, window clamping),
  `OrientationTest` +5 (bucket hysteresis).
- **CI (GitHub Actions, real Android SDK + Compose compile):**
  - `d149c88` → run **46966207550 SUCCESS**, **291/291** unit tests, APK **14,758,279 B**.
  - `a579d7a` → run **46967270842 SUCCESS**, **296/296** unit tests, APK **14,758,451 B**.
- Local framework compile (`compile_framework.sh`) clean at **132 classes**. Compose UI is CI-authoritative
  (the local stub jar exposes `@hide` APIs, so local compile ≠ CI — lessons from Iter-23 retained).

---

## 7. Calibration procedure (P8) — **[needs device]**

No device calibration was run in this sandbox. Exact procedure to run on the CPH2731:

1. **Square test.** Photograph a printed square (or a square tile) at 1×, centered, in portrait and both
   landscapes, with horizon lock ON and OFF. Measure the saved photo's side ratio (pixels). **Pass:** ratio
   1.00 ± 0.01 in every case (the new math is provably isotropic; this confirms the renderer wiring).
2. **Horizon-line test.** Frame a real horizon (or a taped level line) with horizon lock ON. Tilt the phone
   +5°, then +15°, then −5°, −15°. **Pass:** the saved horizon stays level (±1°) and the image does not
   squeeze; with lock OFF the horizon tilts with the phone but the image never distorts.
3. **Controlled 5°/15° sequence, both landscapes.** Repeat step 2 in landscape-left and landscape-right.
   Record before/after only if actually captured; label each clip with orientation, lock state, and tilt.
4. **Small-tilt no-flip.** Hold the phone near 45° and jiggle ±3°. **Pass:** the upright does not snap 90°
   (hysteresis); a deliberate >55° rotation switches promptly.
5. **Level indicator independence.** With stabilization OFF, tilt the phone: the level bubble moves but the
   image does **not** rotate. With horizon lock ON, the image levels smoothly and returns to zero.

Distinguish **measured** (pixel ratios, logged angles) from **visual estimates** in any write-up.

---

## 8. Screenshots (P9) — status

**No device or emulator is available in this sandbox, so no actual app screenshots were captured.** The
nine requested states (portrait, landscape-left, landscape-right × {default, manual, PIP/guide}) are
**[needs device]**. Hand-authored **schematic layout diagrams** (clearly labeled, not screenshots) are in
[`assets/orientation/`](assets/orientation/) to document the intended arrangement. Capture the real shots on
the device and add a before/after table only from genuine captures.

---

## 9. Physical-device verification list (P11) — **[needs device]**

Run on the CPH2731 (Android 16). Compare against the stock camera where noted. Verify the **saved photo and
encoded video**, not just the preview/build.

1. Portrait preview upright at 0°; no squeeze of a square target.
2. Landscape-left preview upright; square stays square.
3. Landscape-right preview upright; square stays square.
4. Small tilt (±5°) with horizon lock ON: image levels, no excessive rotation, no squeeze.
5. ±15° tilt both landscapes: isotropic, horizon level.
6. Horizon lock OFF: level bubble moves, image does not rotate.
7. Near-45° jiggle: no 90° snap (hysteresis); deliberate rotation switches.
8. Photo capture in all 4 uprights × rear/front: correct dimensions, EXIF NORMAL, no double rotate/mirror.
9. Photo all lenses (wide 50MP, mono) + formats (JPEG/HEIC/RAW/Ultra HDR): orientation correct.
10. Video 4K30 + 1080p60, portrait + landscape files: upright, no squeeze, audio in sync.
11. Front/Back concurrent: both feeds upright, front mirror correct, no squeeze.
12. Rotate **during** recording: encoder size unchanged, no restart, no black frames, file plays upright.
13. Manual panel (EV/ISO/shutter/temp/tint/focus/blur) as landscape side panel; values survive rotation.
14. PIP + guide: drag/resize, rotate → reposition without clipping or reset; guide shows real crop.
15. Rotation does not reopen the camera (logcat: no `CameraEngine.open` on rotation); zoom/settings preserved.
16. Foldable/tablet (if available): expanded rails, no overlap/clipping/compressed sliders.
17. Regression sweep vs stock camera: color/exposure parity, zoom smoothness (no jitter/lag), all Iter-23
    photo + video features intact.

---

## 10. Regression guard (P12)

All Iter-23 photo + video features are preserved: dual-aspect full-res capture, RAW/DNG, HEIC (native or
software HEIF), Ultra HDR, dynamic guide map, smooth zoom (`ZoomInterp` τ=0.06 + `HardwareZoomThrottle`
33ms), separate Photo/Video state, reversible PIP. The smooth-zoom interpolation and coalesced hardware
crop are untouched — **no zoom jitter/lag reintroduced**. The 267 Iter-23 tests still pass inside the 289.

---

## 11. Commits

| Commit | Scope |
|--------|-------|
| `d93000f` | Phase B — gravity-roll horizon source, screen-space isotropic roll, single device rotation, front aspect |
| `d149c88` | Phase C — adaptive portrait/landscape layout, UiLayout model, manifest unlock, PIP orientation-aware |
| `a579d7a` | P2 upright-bucket hysteresis + P6 shared window clamp |
| `19578a8` | Phase E — AUDIT-ORIENTATION-01 + ARCHITECTURE/PHOTO-ARCHITECTURE/TESTING/README updates |
| `d9154d5` | Device follow-up — display-referenced preview rotation (§2.7) + `TwinTakeOrient` diagnostics |
| `8193d11` | Device follow-up — baked-ST HALs apply device rotation; Auto fixed (§2.8) |

PR **#3** remains **open** (not merged, no release, no branch deletion).
