# TwinTake — Iteration 20 Audit & Delivery

**Fix squeezed recordings + restore original quality (debugged from the pipeline, not guessed)**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `847059b` (Iter-19) · PR **#2 (OPEN)**

> **Verification status.** No device/emulator, no SDK/Gradle here. Verified by local Kotlin compile of
> `domain/camera/gl/record`, **169** domain tests, and CI run **46919002448** (authoritative for `ui/` + APK;
> compile-error step skipped, all test steps green). Hardware/visual claims are **[needs device]**. Green CI ≠ done.

## How this was debugged (read the actual pipeline)
Traced every recording output path and the encoder/stream config:
- `chooseStreamSize` picks the **largest** 4:3 stream ≥ 3840×2880 for 4K (`videoSizes` is largest-first) →
  the back stream is genuinely high-res; resolution selection is **not** the quality problem.
- Encoders: portrait 2160×3840, landscape 3840×2160 (4K); bitrates 40/48/80 Mbps — adequate.
- Single-lens front **and** back both route through `drawCoverClip` (proven viewport-clip, undistorted).
- **Front/Back concurrent** mode routes the front through `drawFront`, which used `coverUvScale` — a
  UV-scale crop, the exact mechanism previously recorded as **failing on device** (stretch/squeeze).
- The Iter-18 **offscreen FBO** rendered sensor→FBO→encoder (**double resample**) → softening.
- `sharpenStrength` returns **0 below 10× zoom**, so the GL video feed had **no sharpening at 1×**, while the
  camera's native ISP preview is sharpened → the recording looks softer than "original."

## Fixes

### 1 · Squeezed video  `[fixed — needs device confirm]`
`drawFront` converted from `coverUvScale` (UV-scale crop) to the **same proven viewport-clip cover** as
`drawCoverClip`: render the full upright front frame into a virtual viewport matching its own aspect, then
let GL clip the overflow to the window → a true center crop that is never stretched (squares stay squares).
Single-lens front/back were already on the proven path and are unchanged.

### 2 · Not original quality  `[fixed — needs device confirm]`
- **Removed the Iter-18 FBO fast-path.** Encoders now sample the camera texture **once, directly** (single
  pass) into each surface — full sensor detail, no intermediate resample. Deleted `FrameTarget` +
  `BlitProgram` (−202 lines). The proven direct path is the documented guaranteed-undistorted mechanism.
- **Baseline sharpening.** New `ZoomModel.outputSharpen` = gentle 0.15 floor at 1× ramping to full at max
  digital zoom (WYSIWYG, preview + recording). Restores natural crispness the raw GL feed lacked. Kept low
  to avoid halos/noise. Covered by a new unit test.

### 3 · Honest diagnostics
One-shot `TwinTakeRec` **"ENC geom"** log at the first encoded frame: stream dims, rotation, computed upright
aspect, and each encoder's pixel size — so a device log can confirm full-res + correct aspect without guessing.

## Tradeoff (stated honestly)
Reverting the FBO **prioritizes quality/correctness over the unverified 4K throughput optimization**. The
previews-first ordering and encoder low-latency keys (OPERATING_RATE, immediate sync frame, LATENCY=1,
MAX_B_FRAMES=0, LOW_LATENCY) are retained to protect 4K timing. **If 4K frame drops return on your device**,
the `TwinTakeRec` drop counters will show it and the correct next step is a dedicated shared-context encoder
thread (full decoupling) — not the FBO, which cost quality.

## Tests
**169 pass** locally + CI (added `outputSharpenHasBaselineFloorAndRampsToFull`). CI 46919002448 SUCCESS.

## Limitations [needs device]
- Confirm the **recording** (both 9:16 and 16:9, single-lens and Front/Back) is upright, undistorted, and
  visibly sharper than Iter-19. The `ENC geom` log should show stream ≥ 3840×2880 (4K) and encoder
  2160×3840 / 3840×2160 with a sensible `fullAspect`.
- The **landscape 16:9** file derived from a 4:3 sensor held upright is inherently width-limited (the wide
  axis comes from the sensor's shorter side); this is architectural, not a squeeze. Note if it looks soft.
- Front/Back concurrent front source remains 1280×720 (safe for concurrent bandwidth); single-lens front
  uses the full primary stream. Bumping concurrent front to 1080p is a follow-up if your device supports it.
- Baseline sharpen strength (0.15) is a judgment call — confirm it looks natural, not over-sharpened.

## Modified files
`gl/RenderThread.kt` (FBO removed, front viewport-clip, ENC geom log), `gl/Shaders.kt` (BlitProgram removed),
`gl/FrameTarget.kt` (deleted), `domain/ZoomModel.kt` (+outputSharpen), `ui/camera/CameraViewModel.kt`
(outputSharpen), `test/.../ZoomModelTest.kt` (+1). Docs: AUDIT-20, TESTING, napkin, ARCHITECTURE, README.

## Commits & PR
Code **`c28b994`**; CI **46919002448 → SUCCESS**. **PR #2 remains OPEN. Nothing merged/released/deleted.**