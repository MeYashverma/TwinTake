# TwinTake — Architecture

One take, two files. Kotlin + Jetpack Compose (Material 3, dark-first) + Camera2 + OpenGL ES 2/3
+ MediaCodec/MediaMuxer. Single `:app` module, manual DI, no Hilt / Navigation / ExoPlayer
(ponytail: smallest complete implementation).

## Module map (`com.twintake.camera`)

```
domain/   Pure Kotlin, zero Android deps, JUnit-tested locally + CI
  CropGeometry      sensor→9:16/16:9 crop rects (full-height / full-width rule)
  ZoomModel         0.5–100x log dial, hardware/digital split, PiP threshold, presets
  FormatSelection   capability-aware resolution of requested formats (disable+reason)
  Bitrates          bitrate table (res×fps×codec), storage-time estimate
  WhiteBalance      temp/tint → RGGB COLOR_CORRECTION_GAINS
  EisMath           gyro low-pass, horizon roll, warp clamp inside crop margin
  Orientation       ST baked-rotation detection, sensor→display rotation, upright buckets + hysteresis
  LevelMath         gravity-projection horizon roll (robust at all pitch) + display remap
  SamplerRoll       screen-space isotropic horizon roll (A⁻¹·R·A); pixel-map anisotropy probe
  UiLayout          adaptive breakpoint model (width classes, rails, window clamp) — Iteration 24
  HorizonLock       exact inscribed-rectangle crop for full-360° counter-roll — Iteration 25
  StabilizationMode Off / Standard / Horizon Lock + legacy migration — Iteration 25
  MultiFrameSR      align + anti-ghost robust merge + true 2× SR grid reconstruction — Iteration 25
  EnhanceMode       Off / Auto / Enhanced zoom-enhancement gating + frame budget — Iteration 25
  DetailEnhance     multi-scale Gaussian unsharp + mid-tone clarity (honest detail stage) — Iteration 25 rev
  PhotoCropGeometry uniform upright-space photo crops (no stretch)
  FileNaming        take filenames (project, take#, P/L, optional datetime)
  TimeFormat        timer / storage-duration formatting
  TrimPlan          sync-frame-aligned trim ranges
camera/   Camera2 engine (framework code, compile-checked against android.jar)
  CapabilityProbe   per-camera streams/fps/zoom/OIS/EIS/manual ranges, concurrent pairs, encoders
  CameraEngine      device+session lifecycle, repeating request, manual params, zoom, torch,
                    tap-focus, AE/AF lock, single-lens flip, concurrent front/back
  GyroStabilizer    rotation-vector + gyro sensors → EIS warp + horizon roll
  ThermalMonitor    PowerManager thermal status → banner/fallback/safe-stop policy
gl/       EGL + shaders + render thread
  EglCore/WindowSurface   EGL14 context, window surfaces (preview + 2 encoders)
  Shaders           OES sampling, crop/warp/mirror, radial blur, high-zoom sharpen, PiP rounded rect
  RenderThread      camera SurfaceTexture → draw portrait enc, landscape enc, preview (+PiP tracker)
record/   Encoding + muxing
  VideoEncoder      MediaCodec surface-input H.265/H.264, drain thread
  AudioCapture      AudioRecord PCM → peak/RMS meter + AAC encoder → both muxers
  Muxer             synchronized MediaMuxer wrapper (start when all tracks ready)
  DualRecorder      orchestrates 2×video + 1×audio → 2 files; pause/resume PTS offsets;
                    timelapse synthetic PTS; clean EOS; failure cleanup
data/     SettingsRepository (DataStore), ProjectRepository (folders/take counters),
          TakeRepository (MediaStore pending items, export, orphan cleanup)
ui/       Compose screens + components (thin; logic lives in domain/viewmodels)
  camera/   CameraScreen + CameraViewModel + HUD components (top bar, format drawer, zoom dial,
            manual dials, overlays, audio meter, PiP framing rect, banners, countdown, teleprompter)
  review/   ReviewScreen + ReviewViewModel (dual MediaPlayer, synced scrub, trim, export)
  settings/ SettingsScreen (all toggles/selectors from spec)
  theme/    dark-first tokens; camera/review forced dark; settings honors System/Light/Dark
```

## Pipeline

```
Camera2 (back, 4:3 max stream) ──SurfaceTexture(OES)──┐
Camera2 (front, concurrent mode) ──SurfaceTexture(OES)─┤
                                                       ▼
                                              GL RenderThread
                              crop(EIS warp, horizon, zoom, mirror) + blur/sharpen
                                   │                │                 │
                                   ▼                ▼                 ▼
                            portrait encoder  landscape encoder   preview surface
                            (1080×1920/2160×3840) (1920×1080/3840×2160) (+wide PiP tracker >15x)
                                   │                │
                              drain thread     drain thread      AudioRecord→AAC ──┐
                                   ▼                ▼                               │
                              MediaMuxer P ◄──────────── shared audio samples ──────┘
                              MediaMuxer L
                                   ▼                ▼
                          Movies/TwinTake/<Project>/TT_<project>_<n>_P.mp4 / _L.mp4
```

- **Crop rule**: portrait = full sensor height × (9/16 width); landscape = full sensor width ×
  (9/16 height). Neither is a crop of the other (ContentCam parity).
- **EIS**: hardware video-EIS requested when available (else OIS); software gyro warp always
  available inside a 12% margin (20% with horizon lock / zoom-lock). Overlays never recorded.
- **Zoom**: `CONTROL_ZOOM_RATIO` to hardware max (auto lens switching on logical cameras),
  GL centered crop beyond, to 100x. Sharpen pass ≥10x. PiP wide tracker >15x (preview only).
- **Timestamps**: t0 = first camera frame; pause accumulates offset; timelapse synthetic PTS,
  audio off. Audio PTS from AudioRecord monotonic clock.
- **Concurrent Front/Back**: API 30 + declared pair + session-config probe; forced HD/30;
  front composited as rounded PiP (corner tap-to-cycle) into both files and preview.
- **Thermal**: MODERATE banner; SEVERE → auto-downgrade next take (60→30, 4K→HD) with reason;
  EMERGENCY while recording → safe-stop (files finalized).
- **Storage**: pending MediaStore items (save-to-gallery on) or app-external dir (off);
  orphaned pending items cleaned on launch; estimate = free×0.95 / Σbitrates.

## Capability fallbacks (never fake)

| Request | Probe | Fallback |
|---|---|---|
| 4K per format | stream map + encoder size cap | HD, drawer option disabled + reason |
| 60fps | minFrameDurations ≤ 16.6ms at stream size | 30fps, reason |
| Front/Back | API≥30, concurrent pair, session config | mode disabled + reason |
| 0.5x ultrawide | zoomRatioRange.min < 1 | dial starts at 1x |
| OIS/EIS | available modes | software gyro EIS only |
| Temp/Tint | MANUAL_POST_PROCESSING | dials disabled + reason |
| ISO/Shutter | MANUAL_SENSOR | dials disabled + reason |
| H.265 | MediaCodecList at size | H.264 |
| Thermal API | API 29 (minSdk) | always present |

## Design tokens (dark-first instrument panel)

- `CameraBlack #0A0A0B`, `Surface #161618`, `OnSurface #F4F4F2`, `Muted #A3A3A0`
- `RecordRed #E5484D` (record/stop/clipping only), `LevelGreen #7BD88F`, `WarnAmber #F5B84C`
- Guides: portrait corners solid white 45%, landscape dashed white 30%; level line green at ≤1°.
- Type: system sans, tabular numerals (timer, zoom, storage); 11sp labels / 13sp controls /
  28sp timer. Targets ≥48dp; every icon button has a content description.
- One memorable element: the dual-framing viewfinder. Everything else quiet (frontend-design).

## Limitations (honest, `shortcut:` marked in code)

1. Blur is a radial lens-style approximation, not depth-based segmentation.
2. "Super-resolution" zoom is a detail-enhancement sharpen pass, not multi-frame SR.
3. MP4 cannot finalize after process crash → orphaned pending items are deleted on next launch
   (fragmented-MP4 interim files are the future upgrade).
4. Concurrent mode capped HD/30 (platform guarantee); per-device probe may allow less.
5. Horizon lock limited to ±15° roll (crop margin budget); beyond that it clamps.
6. True 100x quality depends on sensor; digital zoom beyond optical max is upscaled.

## Verification strategy

- `domain/` JUnit tests: crop geometry, zoom mapping, format fallbacks, bitrates/storage, WB
  gains, EIS clamp, filenames, trim alignment, time formatting. Run locally (sandbox toolchain)
  and on CI (`testDebugUnitTest`).
- Framework code compile-checked locally against AOSP android.jar (API 35).
- CI (`.github/workflows/build.yml`): `assembleDebug` + `testDebugUnitTest`, APK artifact.
- On-device smoke checklist: `docs/TESTING.md`.

## Deep-audit additions (Iteration 13, 2026-12-02)

- **Single-lens front routing**: the primary camera (front OR back) always feeds the main GL texture and
  the back capture session (`isFront=false`); only the concurrent Front/Back secondary uses the front
  texture/session. Front mirror + orientation are render-param concerns, not session-routing concerns.
- **Render ticker threading**: `CameraViewModel.startTicker` runs on `Dispatchers.Default`; it writes
  `RenderThread.params` (@Volatile) at ~60Hz but pushes UI StateFlow changes only when values change or on
  a throttle (level ~12Hz, elapsed 1Hz, audio meter ~10Hz). Keeps Compose responsive during 4K recording.
- **Manual focus**: `LensCapabilities.minFocusDistance` / `hasManualFocus`; `ManualState.focusMf` +
  `focusProgress`; `FocusMapping.diopters` maps near(0)→far(1) onto [minFocusDistance..0]; applied in
  `CameraEngine.applyManual` via `CONTROL_AF_MODE_OFF` + `LENS_FOCUS_DISTANCE`. AF↔MF only rebuilds the
  repeating request (no session restart). Tap-to-focus shows a transient Compose `FocusRing`.
- **Zoom guide map (Iter16 rebuild)**: a dedicated floating GL window (`previewC` /
  `RenderThread.drawGuideMap` / `CameraScreen.GuideMapWindow`, a third `TextureView`), NOT an inset in
  the main view. `GuideMap.effectiveCrop` derives the yellow rect from the REAL sampler chain (guard
  inset, digital zoom, EIS warp + intentional pan, roll AABB, cover-clip + overscan, overview
  cover-fit), so it shrinks with zoom and moves with actual framing. The wide overview is genuine
  (hardware pinned at min while active; digital zoom on the same texture) and the window is sized to the
  upright full-feed aspect (`guideMapAspect`) so the whole scene shows. Tap-to-recenter pans the digital
  crop (`GuideMap.maxPan/clampPan`, WYSIWYG); drag/expand/reset. Bold yellow rect + dark outline + small
  center marker, no grid. The old in-main `drawTracker` and `ZoomTrackerFrame` overlay were removed.
- **Recording safety**: start blocked while STOPPING; automatic clean stop+save when estimated remaining
  storage <= 5s (non-timelapse).

## Iteration 15 additions (2026-12-01)

- **Start sync (`domain/StartSync.kt`, `record/Muxer.kt`)**: `PtsAnchor` re-anchors the muxer origin to
  the first WRITTEN video sample; video+audio shifted by that constant (no stretching), audio lead-in
  trimmed. GL `beginRecording`/`endRecording` attach encoder windows + clock atomically; the clock only
  advances when an encoder window is valid. Fixes the 4K fast-forwarded opening (encoder warmup lag).
- **Tap-to-focus (`domain/GuideMap.kt`)**: `tapToSensor` maps a preview tap through the live sampler
  chain (zoom/warp/roll/guard/cover/rotation) to sensor AF/AE coords; `RenderThread.backBakedRotation`
  exposes the HAL baked-rotation flag for parity. `CameraEngine.tapFocus` is a one-shot AF trigger.
- **Level (`domain/LevelMath.kt`)**: gravity-projection roll from the rotation matrix (no gimbal lock),
  display-rotation remap, angle-wrapping low-pass; published via `EisWarp.levelRollDeg`/`levelValid`,
  independent of the EIS warp. Numeric readout in `PreviewGuides`.
- **Preview clipping**: slot B (PiP mini / second Split panel) is a `TextureView`; slot A stays a
  `SurfaceView`. `PreviewFrame.fillCorners` distinguishes them. **(Iter16: the rounded clipping moved
  from `clipToOutline` into GL — see Iteration 16 additions; `clipToOutline` over an opaque-black clear
  was the black-corner cause.)**
- **Resizable PiP (`domain/PipMath.kt`)**: pinch-resize + drag (one transform detector), double-tap
  reset; `pipScale`/`pipOffsetX/Y` in `CameraUiState` persist across mode/orientation; bounded + clamped.
- **Independent Front/Back aspects (`domain/FrontBackAspect.kt`)**: per-camera PREVIEW aspect in PiP +
  Split; recording format unchanged. Cycle pill in `BottomControls`.
- **1080p60 detection**: `CapabilityProbe` probes every output size and checks fps across all qualifying
  sizes; AE FPS range locked; `FormatSelection` downgrades honestly.
- **Playback lifecycle**: `ReviewViewModel.pausePlayback`/`stopAndRelease` + `ReviewScreen` lifecycle
  observer release players on leave; secondary player muted (single audible stream).

## Iteration 16 additions (2026-12-02)

- **4K opening (`record/VideoEncoder.kt`, `gl/RenderThread.kt`)**: low-latency encoder keys
  (`KEY_PRIORITY=0`, `KEY_LATENCY=1`, `KEY_MAX_B_FRAMES=0`, `KEY_LOW_LATENCY=1` API30+) reduce first-
  keyframe warm-up backpressure; `scheduleDraw` coalesces camera bursts into one pending GL draw
  (consumes the latest frame). Comprehensive `TwinTakeRec` diagnostics report first-frame delay,
  first-90 intervals, GL sensor-gap drops, encoder warm-up, muxer origin shift / audio lead trim, and a
  stop summary (duration vs expected frames + genuine drops). The Iter-15 `PtsAnchor` is kept as a ~0-shift
  sync safety-net, not a fix for lost frames. **[needs device]** for acceptance.
- **Guide map window (`gl/RenderThread.drawGuideMap`, `ui/camera/CameraScreen.GuideMapWindow`)**: third
  floating `TextureView` (`previewC`), wide overview + bold yellow rect from `GuideMap.effectiveCrop`;
  tap-to-recenter (`GuideMap.maxPan/clampPan`, WYSIWYG pan in `RenderParams.panX/panY`), drag/expand/reset;
  sized to `guideMapAspect`. Separate from Front/Back PiP; drawn only ≥15× Single Lens.
- **True rounded clipping (`gl/Shaders.kt`)**: window-space rounded-rect SDF (`gl_FragCoord` +
  `uResolution` + pixel radius) with a transparent clear for floating windows → alpha-0 corners reveal
  the main `SurfaceView`. `clipToOutline` removed from the mini; `setOverlayRadii` keeps GL radius ==
  Compose border; Split panels square. `drawSolid` resets `uRounded` so overlays aren't SDF-clipped.

## Iteration 17 additions (2026-12-02)

- **Photographic Styles (`domain/PhotographicStyle.kt`, `gl/Shaders.kt`)**: bounded `StyleGrade`
  (warmth/tint/sat/contrast/bright) resolved from preset + 2D pad + undertone; `FrameProgram.setGrade`
  applies it to every texture draw (preview + encoders, WYSIWYG), never to solid overlays. `StylesSheet`
  (glass) with dot pad / undertone slider / presets; TopBar palette toggle.
- **Arc zoom ruler (`domain/ArcZoomMath.kt`, `ui/components/ArcZoomSlider.kt`)**: log zoom↔t, concave-up
  tick arc, red indicator; horizontal drag scrubs. `ZoomBar` = glass zoom pill + arc + glass preset row.
- **Liquid glass (`ui/components/LiquidGlass.kt`)**: `liquidGlass` modifier + `GlassPanel` +
  `GlassIconButton` (translucent gradient + rim + shadow; no universal backdrop blur). Applied to zoom
  pill, manual drawer, styles sheet.
- **Samsung zoom map + icon language**: `drawGuideMap` white rect + thin quadrant grid + center dot;
  `GuideMapWindow` hand icon; `Overlays.ViewfinderCorners` bracket frame on the main view.
- **4K warm-up (`record/VideoEncoder.kt`)**: `KEY_OPERATING_RATE` + immediate sync-frame request so the
  first IDR emits promptly. **[needs device]** for acceptance.

## Iteration 18 additions (2026-12-02)

- **4K FBO fast path (`gl/FrameTarget.kt`, `gl/Shaders.kt` BlitProgram, `gl/RenderThread.kt`)**: render the
  graded/zoomed upright back crop once to an offscreen target, then cheap-blit to both encoders (halves
  expensive 4K sampling). Previews stay direct and draw BEFORE encoders (Record never stalls the view).
  Robust fallback to direct draws if the FBO is unavailable.
- **Moving zoom ring (`ui/components/ArcZoomSlider.kt`)**: tick ring scrolls under a fixed centre indicator
  with haptic ticks on major crossings; drag moves the ring with the finger.
- **Compact top status (`ui/camera/components/TopBar.kt`)**: small glass resolution + fps badges replace the
  wide pill; tap opens the format drawer.
- **Compact Styles tuner (`ui/camera/components/StylesSheet.kt`)**: small pad + thin undertone slider +
  preset strip, seated low over the viewfinder.

## Iteration 19 additions (2026-12-02)

- **Top-bar fit (`ui/components/Hud.kt`, `TopBar.kt`)**: `HudIconButton` 48→40dp so all six actions incl.
  Settings fit; tighter status badges. Fixes the Settings icon being pushed off-screen after Styles added.
- **Full-app glass polish**: `liquidGlass` applied to `HudPill`, `Banner`, `FormatDrawer`, `LensModeToggle`,
  aspect pill, `RecordingStatus`; top/bottom gradient scrims in `CameraScreen` for HUD legibility.

## Iteration 20 additions (2026-12-02)

- **Recording quality/correctness (`gl/RenderThread.kt`, `gl/Shaders.kt`)**: removed the Iter-18 offscreen
  FBO fast-path (`FrameTarget` + `BlitProgram` deleted) — encoders sample the camera texture **once,
  directly** via the proven `drawCoverClip` (no double resample). `drawFront` switched from `coverUvScale`
  (UV-scale crop, fails on device) to the same **viewport-clip** cover (fixes Front/Back squeeze).
- **Baseline sharpening (`domain/ZoomModel.kt`)**: `outputSharpen` = 0.15 floor + ramp to 1 at max zoom,
  applied WYSIWYG so the GL feed isn't softer than the camera's ISP preview at 1×.
- **Encode diagnostics**: one-shot `TwinTakeRec` "ENC geom" log (stream dims, rotation, upright aspect,
  encoder px) for device verification. 4K timing relies on previews-first + encoder low-latency keys; a
  dedicated shared-context encoder thread is the documented next step if 4K drops recur.

## Iteration 24 additions (2026-12-01) — orientation accuracy, geometry & adaptive UI

Full root-cause report: [`ITER24-RESEARCH.md`](ITER24-RESEARCH.md); audit + device procedures:
[`AUDIT-ORIENTATION-01.md`](AUDIT-ORIENTATION-01.md).

- **Horizon roll source (`camera/GyroStabilizer.kt`)**: horizon lock now uses the **gravity-projection
  roll** (`LevelMath.rollFromRotationMatrix`), not `getOrientation()[2]` (gimbal-degenerate at pitch ≈±90°,
  which caused huge counter-rotation for a tiny tilt). Gated on `levelValid`, remapped via
  `forDisplay(levelRoll, quarterTurns, 0)`, clamped to ±`EisMath.rollCapacityDeg`. The level indicator stays
  horizon-only and never rotates the image unless horizon lock is enabled.
- **Isotropic roll (`domain/SamplerRoll.kt`, `gl/TexTransform.kt`)**: the horizon roll is applied as a
  **screen-space** rotation `A⁻¹·R(ψ)·A` (`A = diag(viewportW, viewportH)`), not in normalized sensor space.
  The pixel map is provably isotropic for any roll (anisotropy 1.00000 vs the old 1.1628 at 15°) — a square
  stays a square. `TexTransform.build` gained `outputAspect`; the upright rotation stays texture-space.
- **Single device-rotation source (`domain/CropGeometry`, `CameraViewModel`)**: `quarterTurns` (gravity) is
  the only physical-rotation input; `displayRotationDeg` is no longer added (it double-counted once the UI
  unlocked). `windowManager`/`displayRotationDeg()` removed. Upright buckets gained **10° hysteresis**
  (`Orientation.quarterTurnsStable`) so noise near a 45° boundary never snaps the image 90°.
- **Front cover aspect (`gl/RenderThread.kt`)**: `drawFront` derives aspect/texel/outputAspect from the real
  front stream dims (`frontInputSurface(w,h)`), not a hardcoded 1280×720.
- **Adaptive UI (`domain/UiLayout.kt`, `ui/camera/CameraScreen.kt`)**: activity unlocked (`fullSensor` +
  `smallestScreenSize` configChanges). Decisions from actual window dimensions (Material 600/840 width
  classes; "expanded" = shorter side ≥600dp so a rotated phone keeps compact rails). Portrait keeps its
  hierarchy; landscape is a designed **left context rail / maximized center preview / right control rail**,
  both rails scrollable, manual as a left side panel. PIP main is orientation-aware; mini + guide clamp via
  the tested `UiLayout.clampWindowOrigin` (reposition on rotation, no reset). Insets/cutouts handled.
- **Lifecycle (P7)**: `configChanges` keeps the activity alive; the camera session targets the RenderThread's
  input SurfaceTextures (not the preview SurfaceViews), so rotation never reopens the camera. Recording
  encoder dims lock at start; manual/zoom/PIP/guide/layout survive rotation (ViewModel state).
- **Tests**: +`SamplerRollTest`, `OrientationModelTest`, `UiLayoutTest`, +6 `OrientationTest` (incl. the
  baked-ST landscape invariant). Domain 291/0 (35 classes); CI **298/298**. All hardware behavior
  **[needs device]** — see the audit's calibration +
  17-item device list. No device screenshots captured; schematic diagrams in `docs/assets/orientation/`.

## Iteration 25 additions (2026-12-01) — Horizon Lock, multi-frame SR (portrait-locked after revision)

> **REVISION (on-device feedback):** auto-rotation was **removed** — the camera is **locked to portrait**. The
> per-icon rotation (`UiOrientation`, `LocalIconRotation`) and the landscape reflow (`LandscapeCameraHud` etc.)
> described below were **deleted**; the gravity `OrientationEventListener` is gone. Display-referenced upright
> (0 when locked), `rotationOffset` calibration and Horizon Lock are retained. The zoom enhancement was also
> overhauled: **full-sensor burst capture** + `DetailEnhance` (multi-scale unsharp + clarity). CI now **346/346**.
> The orientation-aware-controls bullet below is historical. See `AUDIT-25.md` §0 and `ORIENTATION-UX.md`.

Engineered improvements on the existing architecture (no rewrite). Pure logic unit-tested locally +
CI; framework/Compose compiled on CI. All on-device behavior on the CPH2731 **[needs device]**.
Full detail: `ITER25-RESEARCH.md`, `AUDIT-25.md`, `HORIZON-LOCK.md`, `AI-IMAGING.md`, `ORIENTATION-UX.md`.

- **Horizon Lock (`domain/HorizonLock.kt`, `domain/StabilizationMode.kt`, `camera/GyroStabilizer.kt`,
  `gl/RenderThread.kt`)**: a dedicated Off / Standard / Horizon Lock mode. Horizon Lock publishes the
  **unclamped** gravity roll (`GyroStabilizer.fullHorizon`, independent of the translational warp so hardware
  EIS keeps handling translation) and `drawCoverClip` multiplies the cover viewport by the exact
  `HorizonLock.cropScale(imageAspect, outputAspect, roll)` — the largest output-aspect rectangle inscribed in
  the rotated upright image. Shared by preview AND both encoders (WYSIWYG); no black corners, no stretch.
  Verified crop: 4:3→16:9 worst ≈1.53× at ~60°, 4:3→9:16 ≈1.10×; coverage proven at every angle. Legacy
  `horizonLock=true` migrates to Standard (it was only small-angle leveling). Persistent TopBar mode badge.
- **Orientation-aware controls — HISTORICAL, removed in the revision (`domain/UiOrientation.kt`,
  `ui/components/Hud.kt`, `ui/camera/CameraScreen.kt`)**: the original design added per-control icon rotation
  on the Iter-24 adaptive layout. **Deleted after on-device feedback** (portrait lock); kept here only as a
  record. `LocalIconRotation`
  (provided from the stabilized `quarterTurns` at the screen root) drives each `HudIconButton` glyph via
  `animateFloatAsState` + `graphicsLayer rotationZ`, accumulating a continuous shortest-path angle
  (`UiOrientation.shortestDelta`). The layout reflows separately; the whole UI is never rotated; click targets
  stay fixed; no camera restart. Five orientation concepts (physical/sensor/preview/UI-layout/recording) stay
  separated. Rotation sign + full coverage **[needs device]**.
- **Multi-frame SR (`domain/MultiFrameSR.kt`, `domain/EnhanceMode.kt`, `domain/DetailEnhance.kt`,
  `photo/PhotoEnhancer.kt`, `photo/PhotoCaptureEngine.kt`, `camera/CameraEngine.kt`)**: honest Off / Auto /
  Enhanced zoom enhancement. At high zoom (JPEG, rear) `applyFullSensorZoom` captures the **full sensor** and
  the zoom is applied as a software crop (`glScale = 1/totalZoom`), so the burst frames carry genuine subpixel
  detail (a HAL-zoomed JPEG is already upscaled/soft). `captureBurst` grabs ≤8 frames within the ≤1400px working
  budget; `PhotoEnhancer` uprights/zoom-crops each, picks the sharpest base, aligns (integer + subpixel
  SAD/parabola on a half-res proxy), motion-gates, then `MultiFrameSR.reconstruct` splats subpixel-offset samples
  onto a 2× grid with Gaussian M-estimator anti-ghost weights (holes interpolated, never hallucinated), transfers
  luma onto base colour, applies a **multi-scale sharpen + mid-tone clarity** stage (`DetailEnhance`, stronger for
  Enhanced than Auto), and encodes via the refactored `PhotoProcessor.processRegion` (gain map preserved). The
  full-res un-enhanced original is kept with EXIF; cancellable, off-main-thread, graceful fallback. In **Auto** it
  engages only when the cropped region fits the working resolution (≈≥3× on a 4096-px sensor); below that it is a
  no-op by design. Classical MFSR (Pixel Super Res Zoom approach), **not** neural hallucination; no model/cloud.
- **Tests**: +`HorizonLockTest` (12), `StabilizationModeTest` (6), `MultiFrameSRTest` (13), `EnhanceModeTest` (7),
  `DetailEnhanceTest` (10); −`UiOrientationTest` (6, removed). Domain **339/0** locally; CI **346/346**
  (339 domain + 7 UI-state).
