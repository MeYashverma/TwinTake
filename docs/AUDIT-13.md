# TwinTake — Deep Engineering Audit & Fixes (Iteration 13)

Branch `arena/d15cba90-twintake` (from `main` @ `8e487ae`). Scope: investigate the existing app, fix
confirmed bugs at the root cause, improve performance, and complete unreliable camera features — without
rewriting working code or faking capabilities.

**Verification legend:** [unit] = domain unit test passes locally + CI; [compile] = compiles (framework
locally, full app in CI); [device] = requires physical retest (not available in this sandbox).

---

## 1. Confirmed bugs → root causes → fixes

### 1.1 Mirror / flip freezes the preview  [compile + device-retest]
- **Root cause:** in single-lens mode `CameraEngine.open` called `openDevice(primary.id, isFront =
  facingFront)`. For a front primary, `isFront=true` routes to `frontSurface`, which is only created in
  concurrent Front/Back mode — so it was `null`, `createSession` never ran, and no frames reached the GL
  texture → frozen preview. Flipping back to back worked (backSurface always set). Mirroring is a render
  transform, so the freeze was actually the broken front session.
- **Fix:** single-lens primary always opens with `isFront=false` (feeds `backSurface`/`backTex` + back
  session). Front mirror + rotation remain in `RenderParams`. Mirror/flip now never restarts the pipeline.

### 1.2 Manual controls unresponsive  [compile + device-retest]
- **Root cause:** `DialSlider` used `pointerInput(enabled) { … onProgress(progress + delta) }`. The closure
  captured `progress` at gesture start and never refreshed (keyed only on `enabled`), so every drag delta
  was added to a frozen base value — the dial never tracked the finger and the camera output barely moved.
- **Fix:** `rememberUpdatedState(progress)` + `rememberUpdatedState(onProgress)` read inside the gesture.
  Also `CameraEngine.setManual` now coalesces rapid updates (`manualPending`) so a drag doesn't flood
  `setRepeatingRequest` (preview stability). EV/Temp/Tint/ISO/Shutter/Blur all drive real CaptureRequests
  (or the shader for Blur); ISO/shutter switch AE off, WB switches AWB off, all capability-gated.

### 1.3 No first-class manual focus  [unit + compile + device-retest]
- **Added:** `LENS_INFO_MINIMUM_FOCUS_DISTANCE` probe (`hasManualFocus`); `ManualState.focusMf/focusProgress`;
  `FocusMapping.diopters` (near 0 → far 1 mapped onto [min..0] diopters); ManualDrawer **Focus** tab with
  AF/MF chips (MF disabled on fixed-focus lenses) + near→∞ dial; engine applies `CONTROL_AF_MODE_OFF` +
  `LENS_FOCUS_DISTANCE` for MF, `CONTINUOUS_VIDEO` otherwise. AF↔MF only rebuilds the repeating request —
  no session restart, no preview freeze. Tap-to-focus shows a transient amber `FocusRing`; long-press locks
  AE/AF. Never advertised when unsupported.

## 2. Performance

### 2.1 UI lag during 4K recording  [compile + device-retest]
- **Root cause:** the 60Hz render ticker ran on the **main** thread and pushed a StateFlow update every
  tick (zoom/level/elapsed), recomposing the HUD/controls continuously; audio meter updated at capture rate.
- **Fix:** ticker moved to `Dispatchers.Default`; `render.params` (@Volatile) still updated at full rate, but
  UI pushes are throttled/changed-only (zoom while animating, level ~12Hz, elapsed 1Hz, audio ~10Hz). Idle no
  longer recomposes at 60Hz. Encoding/muxing already on dedicated threads; no main-thread disk work added.

### 2.2 Genuine 60fps  [unit + compile + device-retest]
- **Root cause:** `chooseStreamSize` preferred a 4:3 buffer; when none reached 60 it fell back to 4:3@30, so
  "60fps" silently recorded 30.
- **Fix:** when `fps>30` and no 4:3 candidate reaches the rate, fall back to a 16:9 stream that does
  (1920x1080@60 / 3840x2160@60). `lockFps` pins `CONTROL_AE_TARGET_FPS_RANGE`; encoder `KEY_FRAME_RATE=fps`;
  EGL PTS = sensor timestamp. `FormatSelection` disables 60 with a plain reason when the encoder/stream can't.

## 3. Zoom mini-viewfinder  [unit + compile + device-retest]
- Rectangle now equals the **true** zoomed region (`ZoomModel.trackerFraction = 1/zoom`, floor 0.02 for
  legibility at 50–100x, ceiling 0.5) instead of `1/sqrt(zoom)`; shrinks proportionally with zoom.
- Dark halo outside the yellow frame + center crosshair → legible on bright and dark scenes.
- `ZoomTrackerFrame` (Compose) rounds the GL inset corners + hairline border (geometry mirrors
  `drawTracker`), no stretch/black edges; reuses the existing texture (no extra camera stream).

## 4. Recording reliability  [compile + device-retest]
- Rapid start/stop race fixed: a new take is blocked while the previous is `STOPPING` (the old stop coroutine
  could otherwise null the new encoder surfaces / overwrite the recorder mid-finalize).
- Storage exhaustion: auto clean stop+save when estimated remaining <= 5s (non-timelapse), avoiding corrupt MP4.
- Pause/resume, EOS drain, muxer finalize, mic-failure fallback reviewed and retained.

## 5. Responsive UI  [compile + device-retest]
- `displayCutoutPadding` added so controls never sit under a notch/cutout; existing status/nav bar insets and
  measured-stage layout retained; overlays/mini positioned to avoid the zoom bar and Record button.

## 6. Tests
- **+17 domain tests** (FocusMapping 6, FormatFps 6, ZoomTracker 5) → **116/116 pass** locally and in CI.
- Existing 99 retained (no regressions).

## 7. Build / CI
- Framework (`domain/camera/gl/record`) compiles locally against AOSP android-35; full Compose app + tests run
  in GitHub Actions (authoritative). See the branch's CI run for the green build + APK artifact.

## 8. Hardware tests actually performed
- **None in this sandbox** (no device/emulator). All camera-behavior items are [compile]/[unit] only and carry
  a device-retest checklist in `docs/TESTING.md`. Previously device-confirmed: 16:9 proportions (batch 9) and
  batch-11/12 framing/stabilization per user feedback.

## 9. Remaining limitations
- Front preview, dial feel, MF, 60fps metadata, 4K lag, tracker appearance need on-device confirmation.
- Audio/video clock-source alignment across `SENSOR_INFO_TIMESTAMP_SOURCE` REALTIME devices is approximate.
- Encoder per-orientation 4K60 validation relies on the landscape probe; exotic HALs may differ.
- Radial blur ≠ depth blur; sharpen ≠ super-resolution; MP4 not finalizable after a hard process crash.

## 10. Files / modules modified
`camera/CameraEngine.kt`, `camera/CapabilityProbe.kt`, `domain/ManualControls.kt`, `domain/ZoomModel.kt`,
`gl/RenderThread.kt`, `ui/components/DialSlider.kt`, `ui/camera/CameraViewModel.kt`, `ui/camera/CameraUiState.kt`,
`ui/camera/CameraScreen.kt`, `ui/camera/components/ManualDrawer.kt`, `ui/camera/components/Overlays.kt`;
tests `FocusMappingTest`, `FormatFpsTest`, `ZoomTrackerTest`; docs README/ARCHITECTURE/TESTING/napkin/this file.