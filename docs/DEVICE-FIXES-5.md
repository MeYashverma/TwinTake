# TwinTake — Device bug batch 5 (rendering, layouts, stabilization)

All reported issues are addressed on branch `arena/104fffab-twintake`. CI run **46822871022** is
green: **86/86 unit tests**, full Compose + Camera2 + GL + MediaCodec app compiled,
`TwinTake-debug-apk` artifact produced (14,445,041 bytes).

## 1. Aspect-ratio stretching — fixed with GL center-crop (never squash)

- New `CropGeometry.coverToAspect(crop, sensorW, sensorH, rotation, surfaceW, surfaceH)` computes the
  source region's **screen-space aspect after the output rotation** and **center-crops** the longer
  axis until it exactly matches the destination surface's aspect.
- `RenderThread.drawBack` and `drawFront` now run every feed (both previews **and** both encoders,
  back **and** front) through this before building the texture transform. The GL quad fills the
  surface, so matching the sampled region's aspect to the surface aspect guarantees **1:1 pixel
  proportions** — circles stay round and vertical lines stay vertical in **both 9:16 and 16:9**, for
  any surface size. When the surface already matches the target aspect it's a no-op (framing kept).
- This is defensive: even if a surface is sized slightly off, the image is center-cropped to fill,
  never stretched.

## 2. Black screen in Split View — fixed with a continuously-running pipeline

- The two preview `SurfaceView`s are now **persistent** (always composed). Toggling PiP ↔ Split only
  **re-positions and re-sizes** them — it never destroys/recreates the surfaces or the Camera2 session.
- `CameraViewModel.attachPreviewA/B` are **idempotent** (a resize re-delivers the same `Surface`
  object, so the re-attach is skipped), and `RenderThread.setPreviewSurfaces` tracks the bound
  `Surface` per slot and only recreates an EGL window when the `Surface` genuinely changes.
  `WindowSurface.makeCurrent()` re-queries the EGL size each frame, so a resize is picked up instantly.
- The single Camera2 → `SurfaceTexture` → GL pipeline keeps drawing on every captured frame throughout
  the toggle, so switching is **instant with zero black frames**. Both viewports render from the same
  live texture.

## 3. ContentCam's exact 2-mode layout toggle

- Removed the broken "3rd" swapped/squeezed state. There are now **exactly two modes** per camera mode,
  toggled by the **Layout Switcher (right of Record)** *and* by the **PiP expand icon (↗↙)**, which now
  switches Mode 1 ↔ Mode 2 instead of moving the box to the center.
- **Single Lens — Mode 1 (PiP):** full-screen 9:16 main + a **draggable, center-cropped 16:9 mini**,
  default **middle-right above the zoom bar** (clamped so it never covers the controls).
  **Mode 2 (Stacked Split):** true 9:16 on top + true 16:9 below, both live, centered between the bars.
- **Front/Back — Mode 1 (PiP):** full-screen Rear + floating 9:16 Front mini.
  **Mode 2 (Side-by-Side Split):** Back (left, 9:16) | Front (right, 9:16), clean rounded corners.
- Split panels and the mini live in the measured region **between** the top bar and bottom controls,
  so they never overlap the zoom pills or Record button.

## 4. Zoom bar & HUD text overlap

- The **remaining-time estimate ("14h 10 min left")** now sits **cleanly above the zoom pill row** with
  proper vertical spacing — it no longer overlaps the ruler ticks.
- The zoom control is **compact by default** (just the `1x / 2x / 5x / 10x / 30x / 100x` pills). The fine
  tick ruler **auto-shows only while you're actively changing zoom** (pinch, preset, or scrubbing the
  dial) and **auto-hides 2 seconds after** the last change.
- The **Zoom Mini Viewfinder (≥15x)** — the 1x wide-angle feed with a live amber framing reticle — now
  renders in the **upper-right** (≈12% down from the top so it clears the translucent top bar) and never
  collides with the middle-right 16:9 PiP. It rides on the main view only; the mini never carries it.

## 5. Camera shake / micro-jitter / stabilization (preview + recordings, up to 4K60)

**Hardware (Camera2):**
- Queries `CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES` and `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`.
- API 33+: prefers `CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION` (stabilizes the stream we
  feed GL, so **both the viewfinder and recordings** are hardware-stabilized). Otherwise
  `VIDEO_STABILIZATION_MODE_ON` **plus `LENS_OPTICAL_STABILIZATION_MODE_ON` when the lens reports OIS**
  (optical absorbs high-frequency shake, EIS the low-frequency drift) — capability-gated so the modes
  don't silently disable each other. Falls back to OIS alone where there's no EIS.

**Real-time gyro EIS ("Ultra Stabilization"):**
- `GyroStabilizer` subscribes **`TYPE_GYROSCOPE` at `SENSOR_DELAY_FASTEST`** (high-frequency micro-jitter)
  alongside the rotation-vector (the OS gyro+accel+mag fusion) as a **complementary filter**: the fused
  orientation gives a drift-free, correct-sign smooth camera path; the warp = (smooth − current) absorbs
  shake while intentional pans are followed. Gyro roll adds high-frequency roll stabilization.
- Smoothing is **rate-independent** (`alpha = 1 − e^(−dt/τ)`, `EisMath.alphaForDt`) with a time constant
  that **grows with zoom** (5x/10x/50x/zoom-lock) and with **Ultra mode**, so 10x–100x framing stays
  steady. An **overscan crop margin (~12%, 20% with horizon/zoom-lock)** reserves headroom so the warp
  never exposes black edges.
- The warp is applied to **both the live preview and the recordings** (shared `RenderParams`), inside
  the GL texture transform.
- New **Settings → Ultra stabilisation** toggle.

**Frame jitter / stutter:**
- `CONTROL_AE_TARGET_FPS_RANGE` is **locked** to the best available fixed range (`LensCapabilities.bestFpsRange`
  prefers `[fps, fps]`, else the tightest range reaching fps) so auto-exposure can't lengthen frames and
  drop FPS mid-recording in low light.
- GL rendering is driven directly by `SurfaceTexture.setOnFrameAvailableListener` on the dedicated GL
  thread; each output's `EGLExt.eglPresentationTimeANDROID` is set to the frame timestamp — the sensor
  timestamp for previews and the recorder-clock-mapped PTS for encoders — for steady pacing.

## Tests & verification

- **86/86 domain unit tests** pass locally and in CI. New coverage: `CropGeometryTest.coverToAspect*`
  (no-op on matching aspect; center-crops to a square without stretching; preserves center) and
  `EisMathTest.timeConstantGrowsWithZoomAndUltra` / `alphaForDtIsRateIndependent`.
- Framework (`camera/`, `gl/`, `record/`, `domain/`) compile-checked against AOSP `android.jar` (API 35).
- Full Compose UI compiled in CI (run 46822871022, success). Added `androidx.compose.animation` for the
  ruler show/hide.

## Honest limits / on-device retest checklist

Camera/GL/sensors can't run in CI — please verify on the phone:
- [ ] 16:9 PiP / Front PiP / split boxes show **undistorted** images (a circle stays round; vertical
      lines stay vertical) in both 9:16 and 16:9.
- [ ] Toggling PiP ↔ Split is **instant with no black frames**, in both camera modes; the camera never
      restarts. The expand icon switches modes (not just re-centers).
- [ ] Single PiP mini defaults middle-right above the zoom bar and is draggable without covering controls.
- [ ] Remaining-time text sits above the pills (no overlap); the ruler appears only while scrubbing and
      hides ~2s after; ≥15x tracker is upper-right and clear of the PiP.
- [ ] Hand shake / micro-jitter visibly reduced in **both preview and recorded video**; pans stay smooth;
      zoomed (10x–100x) framing is steady; Ultra mode smooths harder. No black edges from the warp.
- [ ] FPS stays locked (ffprobe shows constant frame rate; no low-light FPS drop).
- Approximations unchanged: the EIS smoother is a first-order low-pass complementary filter (not a literal
  2nd-order spring); horizon lock ±15°; hardware EIS may report OFF at 4K60 on some HALs (gyro EIS carries
  it); Front/Back is HD ≤ 30 fps (hardware-gated); radial blur ≠ depth blur; sharpen ≠ true super-resolution.
