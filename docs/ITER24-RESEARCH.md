# Iteration 24 — Phase A root-cause investigation

Target: OPPO K13 Turbo Pro 5G (CPH2731), Android 16 / ColorOS 16. Branch `arena/b894fdff-twintake`, PR #3.
Scope: camera orientation accuracy, sensor→display transforms, image geometry, responsive UI. No unrelated features.

## Pipeline traced (where orientation lives)

| Stage | File | What it does |
|---|---|---|
| Physical device rotation | `CameraViewModel.setupOrientation` | `OrientationEventListener` → `quarterTurns` (0..3, accelerometer, 45° bands) |
| Display rotation | `CameraViewModel.displayRotationDeg` | `windowManager.defaultDisplay.rotation * 90` |
| Gyro / gravity | `camera/GyroStabilizer.kt` | `TYPE_GYROSCOPE` (rad/s, integrated) + `TYPE_ROTATION_VECTOR` (fused) → `EisWarp(dx,dy,rollDeg,levelRollDeg,levelValid)` |
| Gravity level | `domain/LevelMath.rollFromRotationMatrix` | gravity-projected roll (robust at all pitch), `forDisplay` remap |
| Sensor→display rotation | `domain/CropGeometry.outputRotation` | `sensorOrientation ∓ (quarterTurns*90 + displayRotationDeg)` |
| Preview transform | `gl/TexTransform.build` | upright rotation + **roll added to the same angle** + zoom + EIS + mirror, then ST matrix |
| Cover geometry | `gl/RenderThread.drawCoverClip/drawFront` | uniform virtual-viewport cover (proven Iter-20, no stretch) |
| Photo orientation | `photo/PhotoProcessor` + `domain/PhotoCropGeometry` | EXIF normalize → `uprightRotation` → mirror → upright-space crop → grade → encode; EXIF written NORMAL |
| Video orientation | `record/VideoEncoder` | `KEY_ROTATION = 0` (pixels already upright via GL) |
| UI orientation | `AndroidManifest.xml` | **`android:screenOrientation="portrait"`** — activity locked |

## Root causes (confirmed)

### A1 — Excessive image rotation on small tilt
`GyroStabilizer.publish()` sources the horizon-lock roll from **`SensorManager.getOrientation()[2]`**
(`absRollDeg`). That roll term is **gimbal-degenerate when the phone points at the horizon (pitch ≈ ±90°)** —
exactly the shooting posture. Near the singularity, a small physical tilt produces large swings in
`orientation[2]` (and azimuth), so horizon lock counter-rotates the image by up to the ±15° cap for a tiny
tilt. The level indicator already avoids this by using the **gravity-projection roll** (`LevelMath`), but the
horizon correction does not — two different measurements of the same physical rotation, one of them broken.
`LevelMath`'s own KDoc documents this exact degeneration. **Fix:** source the horizon roll from the same
gravity-projection roll, remapped to the preview frame; gate on `levelValid` (undefined near face-up/down).

### A2 — Image squeezing / distortion (proven numerically)
`TexTransform.build` adds the horizon roll to the upright rotation **in normalized sensor texture space**
with `wc = hc`. Because the sensor is non-square (4:3) and the cover viewport aspect is fixed to the upright
content, a roll in normalized space is **anisotropic in pixel space**. A numerical probe of the exact sampler
math (4032×3024 sensor, upright 90°, viewport 0.75) gives the screen↔texture singular-value ratio:

| roll | anisotropy (1.0 = perfect) |
|---|---|
| 0° | 1.0000 |
| 5° | 1.0521 |
| 10° | 1.1066 |
| 15° | **1.1628** |

So a 15° horizon roll squeezes the image ~16% — a square becomes a rectangle. This is the distortion, and it
is coupled to A1 (the degenerate source drives large rolls). **Fix:** apply the horizon roll as a
**screen-space rotation of the output quad** (`A⁻¹·R(ψ)·A`, `A = diag(viewportW, viewportH)`). The pixel map
then factors as `[upright-only isotropic map] · R(ψ)` → **anisotropy exactly 1.00000 for any ψ** (verified).
The upright rotation stays in the proven texture-space path; only the roll moves to screen space. Sign
verified by probe: `ψ = +gravityRoll` levels the horizon; `ψ = −gravityRoll` doubles the tilt.

### A3 — Latent double rotation when the UI is unlocked
`outputRotation` and `LevelMath.forDisplay` sum `quarterTurns*90 + displayRotationDeg`. Today the activity is
portrait-locked so `displayRotationDeg` is always 0 and the sum is harmless. Once the UI is unlocked for
landscape, the accelerometer `quarterTurns` and the display rotation track the **same** physical rotation, so
adding both **double-counts** (preview rotated 180° in landscape). **Fix:** use a single gravity-referenced
device rotation (`quarterTurns`) for preview/photo/level; do not add the display rotation on top. This keeps
the proven Iter-20 gravity-upright preview behavior in both orientations.

### A4 — UI cannot adapt to landscape
`AndroidManifest.xml` locks `android:screenOrientation="portrait"`. The UI never rotates, so landscape is the
portrait layout letterboxed. `configChanges` already prevents activity recreation but lacks `smallestScreenSize`.
**Fix:** unlock (`fullSensor`), add `smallestScreenSize`, and build a real adaptive landscape layout from
available window dimensions (breakpoints, not a portrait/landscape boolean).

### A5 — Front cover geometry hardcodes 1280×720
`drawFront` computes the cover aspect from a hardcoded 1280×720. The front stream is configured to 1280×720
today so it matches, but any other front size would squeeze. **Fix:** drive it from the actual front stream
dimensions (defensive; no behavior change at 1280×720).

## What is NOT broken (verified, must not regress)
- `drawCoverClip`/`drawFront` virtual-viewport cover is **uniform** (circles stay circles) — Iter-20 fix intact.
- `PhotoCropGeometry.aspectCrop`/`zoomedRegion` are uniform center-crops — no stretch; photo squeeze is not here.
- Photo writes EXIF `ORIENTATION_NORMAL` after pixel normalization; video `KEY_ROTATION=0` — **no double
  pixel+EXIF rotation**.
- Gyro integration units are correct (`values[2]` rad/s × dt s → radians; `toDegrees` only at publish). The
  bug is the **roll source** (A1), not the integration.
- Level indicator (`LevelMath.forDisplay`) is correct and independent — keep it; only fix its remap input (A3).

## Fix plan
- **P1/P2/P3 (orientation+geometry):** gravity-roll horizon source; screen-space isotropic roll; single
  gravity-referenced device rotation; front aspect from real dims. Pure math extracted to `domain/SamplerRoll`
  and unit-tested (isotropy + horizon sign + sensor→display mapping + angle wrapping).
- **P4/P5/P6 (adaptive UI):** unlock activity; `domain/UiLayout` breakpoint model (pure, tested); landscape
  CameraScreen with side rails + max preview; adaptive manual panel; PIP/guide reposition without reset.
- **P7 (lifecycle):** rotation updates transforms/layout only — no camera reopen on rotation; preserve
  manual/zoom/PIP; recording orientation policy unchanged.
- **P8/P9/P11 (calibration + device + screenshots):** cannot run in this sandbox (no device/emulator). Provide
  exact procedures + a calibration math harness; mark all hardware claims **[needs device]**; fabricate nothing.
- **P10 (tests):** orientation math, geometry isotropy, adaptive-layout breakpoints, lifecycle state.
- **Phase E:** `docs/AUDIT-ORIENTATION-01.md` + update ARCHITECTURE/PHOTO-ARCHITECTURE/TESTING/README.
