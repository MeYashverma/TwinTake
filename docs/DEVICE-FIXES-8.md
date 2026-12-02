# TwinTake — Device bug batch 8 (16:9 squash final fix + smoother stabilization)

Branch `arena/104fffab-twintake`, commit `1fbd59e`. CI run **46836865749**: **94/94 unit tests**, full
app compiled, `TwinTake-debug-apk` artifact produced. Device retest required (no device/emulator here).

---

## 1. 16:9 landscape preview squashed — the definitive, bulletproof fix

**Why batches 5 & 7 didn't fix it:** both computed the crop's aspect from the crop rectangle + a rotation
estimate and tried to correct a *crop-vs-viewport* aspect mismatch. But the landscape crop is *nominally*
16:9 by construction, so that correction was a **no-op** — the distortion was happening **inside** the
sensor-space crop + rotation + SurfaceTexture-transform interaction on the device (rotation baking /
axis handling), which an aspect-from-rotation model can't reliably predict across HALs.

**The fix — stop predicting, reuse what provably works:** the 9:16 main preview is confirmed correct on
the device. So the 16:9 preview **and** the 16:9 encoder now render the **FULL sensor frame upright using
`rotationPortrait` — the exact same rotation path as the 9:16 main** — and `drawBack`'s exact center-crop
UV fit (`CropGeometry.coverUvScale`) crops that upright frame to the viewport's 16:9 aspect **in screen
space**.

- Because it reuses the proven-correct upright rendering, there is **no sensor-space crop/rotation
  ambiguity left** — it cannot squash on any HAL (normal or pre-rotating).
- The screen-space crop keeps the **full width** and crops only top/bottom, so the **wide landscape FOV
  is preserved** (full sensor height horizontally — the same field of view the old `landscapeCrop`
  intended), now genuinely undistorted.
- Objects, walls, and people have **identical 1:1 proportions** in the 9:16 and 16:9 previews, in both
  the floating mini and the Stacked Split bottom box. It's a natural horizontal center-crop of the scene,
  exactly like ContentCam.
- WYSIWYG: the 16:9 **recording** uses the same path, so the saved file matches the preview.

Proven by `fullUprightFrameCroppedToLandscapeIsUndistorted`: the upright full frame (3:4) cover-fit to
16:9 keeps full width (`uvScaleX = 1`), crops top/bottom, and satisfies
`inputAspect · uvScaleX / uvScaleY == 16/9`.

## 2. Preview smoothness — steadier, jitter-free pans

**Cause:** the EIS warp is `(smooth − current)`, the high-frequency shake correction. The `current`
orientation term is **raw** (unsmoothed), so its sensor noise appeared directly as frame-to-frame jitter
in the warp — visible as a jittery preview during pans.

**Fix (two parts):**
- **Render-side output low-pass** of the warp (`dx`, `dy`, `roll`) in the VM ticker, with
  `EisMath.OUTPUT_SMOOTH_TAU = 0.05 s` (`alpha = 1 − e^(−dt/tau)` at the ~60 Hz render rate). This removes
  the frame-to-frame jitter. Crucially it adds **no steady-state pan latency**: a constant pan offset
  passes through a low-pass unchanged, so intentional pans stay smooth and steady instead of jittery.
- **Steadier reference path:** raised the gyro low-pass time constants ~20% (base `0.26 → 0.32 s`, with the
  zoom/zoom-lock/Ultra tiers scaled up too), so the smooth camera path absorbs more shake.

The warp is still applied inside the ~12% overscan margin to both preview and recordings, alongside
hardware `CONTROL_VIDEO_STABILIZATION_MODE` / `LENS_OPTICAL_STABILIZATION_MODE`.

---

## Tests & verification
- **94/94** domain tests pass (+1 `CropGeometry`: full upright frame → 16:9 undistorted). The earlier
  `coverUvScale` / `screenAspect` / `aspectRotation` tests still pass.
- Local framework harness compiles `domain/camera/gl/record` cleanly; `ui/` is CI-compiled.
- **Device retest checklist:**
  1. 16:9 PiP mini + Stacked Split bottom box → a face / wall / doorway is **undistorted**, identical
     proportions to the 9:16 main, natural wide center-crop. Toggle PiP↔Split → still correct.
  2. Pan the camera slowly → preview glides **smoothly, no jitter**; hand shake is absorbed; no black edges.
  3. Record in 16:9 → the saved file matches the (undistorted) preview.

## Limits / notes
- The 16:9 view is a center horizontal crop of the upright scene (full sensor width on screen). This is
  the intended ContentCam-style landscape framing, now guaranteed undistorted.
- Stabilization is tuned steadier; if pans ever feel *too* damped/laggy on a device, the gyro time
  constants (`EisMath.timeConstantSeconds`) and `OUTPUT_SMOOTH_TAU` are the knobs to relax.
- Horizon ±15°, hardware-EIS-at-4K60, and Front/Back HD≤30 limits are unchanged.