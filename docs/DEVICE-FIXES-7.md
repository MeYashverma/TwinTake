# TwinTake — Device bug batch 7 (16:9 squash, zoom reticle, stabilization hookup, HUD spacing)

Four issues addressed on branch `arena/104fffab-twintake`, commit `58ef0e7`. CI run **46832604590**:
**93/93 unit tests** (86 prior + 7 new), full Compose + Camera2 + GL + MediaCodec app compiled,
`TwinTake-debug-apk` artifact produced. Device retest still required (no device/emulator here).

---

## 1. Squashed / stretched 16:9 preview — fixed with exact center-crop UV math

**Symptom:** in the floating 16:9 PiP window and the bottom 16:9 Stacked Split box, the image was
squashed vertically / stretched horizontally — the portrait-oriented frame was being mapped 1:1 into a
16:9 rectangle.

**Fix:** every preview viewport now computes an **exact center-crop UV scale** from the rotated frame's
screen aspect (`inputAspect`) and the viewport aspect (`outputAspect`), applied about UV 0.5:

- `CropGeometry.coverUvScale(inputAspect, outputAspect)`:
  - `inputAspect < outputAspect` (tall frame into a wide 16:9 box): `uvScaleX = 1`,
    `uvScaleY = inputAspect / outputAspect` → crops **top/bottom** cleanly.
  - `inputAspect > outputAspect` (wide frame into a 9:16 box): `uvScaleY = 1`,
    `uvScaleX = outputAspect / inputAspect` → crops **left/right** cleanly.
  - equal aspects → `(1, 1)` (no-op, framing preserved).
- `CropGeometry.screenAspect(crop, sensorW, sensorH, rotationDeg)` gives the crop's **screen-space**
  aspect after rotation (90/270 swap the axes).
- `Orientation.aspectRotation(desired, stHasBaked, calibration)` returns the **effective on-screen
  rotation** = shader rotation + the quarter-turn a pre-rotating HAL bakes into the SurfaceTexture
  transform. This is the key robustness fix: the crop's axis-swap now always matches the orientation the
  image is *actually displayed in*, so a pre-rotating HAL can no longer cause a squash.
- `TexTransform.build(..., uvScaleX, uvScaleY)` prepends a screen-space scale-about-0.5 to the output
  quad (before rotation/zoom/EIS and the ST buffer transform). `RenderThread.drawBack`, `drawFront`, and
  the zoom tracker all compute and pass it per viewport. This replaces the old `coverToAspect` crop-rect
  manipulation in the render path.

**Result:** a person or doorway keeps identical, natural **1:1 proportions** in both the 9:16 and 16:9
previews (ContentCam parity). The encoders are unaffected (their surfaces already match the crop aspect,
so the scale is a no-op there). Proven by the `coverUvScaleUndistortionInvariant` test:
`inputAspect * uvScaleX / uvScaleY == outputAspect` for every case.

## 2. Zoom mini viewfinder (≥15x) — crisp yellow target rectangle

- The tracking box in the top-right wide-feed inset is now a **crisp yellow** (`1.0, 0.92, 0.20`, full
  alpha) framing rectangle with 2–4 px edges and a small **center target dot**.
- Its size scales **inversely with zoom** (`frac = 1/zoom`): a clearly **smaller box at 100x than at
  15x** (e.g. ~22 px at 15x vs the 6 px floor at 100x on a ~324 px inset), so the user can see exactly
  what they're aiming at. The wide feed itself is cover-fit to the inset so it is never distorted.
- Preview-only (GL-drawn on the main portrait view), never recorded.

## 3. GyroStabilizer applied to the OpenGL output — VERIFIED

Confirmed the gyro offsets are genuinely fed into the GL texture matrix (not just running in the
background), with an overscan crop margin, alongside hardware stabilization:

- **Chain:** `GyroStabilizer` (gyro + rotation-vector, dedicated thread, `@Volatile warp`) →
  `CameraViewModel` render ticker (16 ms) reads `gyro.warp` →
  `RenderParams.eisDx / eisDy / rollDeg` + `eisInset` →
  `TexTransform.build`: `region = crop.inset(eisInset)` (overscan), `eisDx/eisDy` translate the sample
  center, `rollDeg` rotates about the crop center → shader samples the warped region.
- **Overscan margin:** `EisMath.margin` = **12%** base (`BASE_MARGIN = 0.12f`, ≈ the requested ~10%),
  20% with horizon/zoom lock. The warp dx/dy are clamped to this margin so edges never show.
- **Hardware stab in parallel:** `CameraEngine.applyStabilization` sets
  `CONTROL_VIDEO_STABILIZATION_MODE` (PREVIEW_STABILIZATION on API 33+, else ON) and
  `LENS_OPTICAL_STABILIZATION_MODE` on the `CaptureRequest`, capability-gated. Gyro EIS carries the
  preview/recordings where the HAL reports OFF (e.g. 4K60).

No code change was needed here — the hookup is correct; this batch documents and confirms it.

## 4. HUD overlap in PiP mode — fixed

- **Remaining-time label** (`"14h 8 min left"`): now has explicit **8 dp vertical padding** and is
  **single-line** (`maxLines = 1`, `softWrap = false`), sitting cleanly above the 1x–100x pill row so it
  can never wrap down into the zoom buttons or the ruler.
- **Floating 16:9 PiP box:** default position raised to **40% of the stage height** (middle-right of the
  viewfinder, slightly above center) so it doesn't touch the 30x/100x pills. Still draggable anywhere
  inside the stage (clamped).

---

## Tests & verification

- **93/93** domain unit tests pass. New: 6 `CropGeometry` (`coverUvScale` tall→wide / wide→tall / no-op /
  undistortion invariant / `screenAspect` swap / portrait-in-landscape-box) + 1 `Orientation`
  (`aspectRotation` matches on-screen orientation, baked vs standard parity).
- Local framework harness compiles `domain/camera/gl/record` cleanly (exit 0). `ui/` is CI-compiled.
- **Device retest checklist:**
  1. PiP 16:9 mini + Stacked Split bottom box → a face/doorway is **undistorted** (round stays round),
     matching the 9:16 main. Toggle PiP↔Split → still correct.
  2. Zoom to 15x → yellow target box appears in the top-right mini; zoom to 100x → box is **smaller**.
  3. Hand shake → preview + recording visibly stabilized (gyro EIS), no black edges; pans stay smooth.
  4. `"… left"` sits above the pills with clear spacing; the 16:9 PiP mini clears the 30x/100x pills.

## Limits / notes

- The UV center-crop is a "cover" fit: when a viewport's aspect differs from the feed's, the longer axis
  is cropped (never stretched). This is the intended ContentCam behavior.
- Overscan is 12% (slightly above the ~10% requested) to give the warp + horizon roll safe headroom.
- Gyro EIS smoothing, horizon ±15°, hardware-EIS-at-4K60, and Front/Back HD≤30 limits are unchanged.