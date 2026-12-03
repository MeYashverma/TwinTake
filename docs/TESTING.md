# TwinTake — Testing & Verification

## Automated (run on every push via `.github/workflows/build.yml`)
- `:app:assembleDebug` — full Compose + Camera2 + GL + MediaCodec compile, APK artifact.
- `:app:testDebugUnitTest` — **346 unit tests** (339 domain + 7 UI-state). Domain: crop geometry +
  center-crop aspect + exact UV cover-fit, zoom split, format fallbacks, bitrates/storage, white
  balance, EIS clamp + rate-independent damping, manual mapping, filenames, trim, time formatting,
  orientation + effective aspect rotation, guide-map real-crop + tap mapping + crop-pan clamp,
  start-sync origin anchor, gravity level, PiP bounds, Front/Back aspects, Photographic Styles grade,
  arc-zoom ruler geometry. **Iteration 23 adds:** independent RAW/HEIC/Ultra HDR format selection +
  per-format gating, zoom interpolation + hardware-crop throttle, camera-selection mode separation +
  reopen logic, capability-diagnostic formatting, dynamic-guide geometry across 2×–100× with
  hysteresis. **Iteration 24 adds:** screen-space isotropic horizon roll (`SamplerRollTest` — pixel-map
  anisotropy = 1.0 at ψ 0/5/10/15° across sensors + uprights, horizon sign), sensor→display rotation +
  level remap (`OrientationModelTest`), adaptive-layout breakpoints + both landscape directions +
  tablet/foldable + window clamping (`UiLayoutTest`), upright-bucket hysteresis (`OrientationTest` +5).
  **Iteration 25 adds:** full-360° Horizon Lock inscribed-rectangle crop + coverage at every angle +
  worst-case crop (`HorizonLockTest`), Off/Standard/Horizon-Lock mode semantics + legacy migration
  (`StabilizationModeTest`), multi-frame SR alignment/subpixel/anti-ghost merge/true-SR-beats-upscale/noise
  reduction (`MultiFrameSRTest`), enhancement gating + frame budget (`EnhanceModeTest`), and the honest detail
  stage — Gaussian kernel/blur, unsharp edge overshoot, mid-tone clarity, strength scaling (`DetailEnhanceTest`).
  **Revision:** auto-rotation removed (portrait lock); `UiOrientationTest` deleted with the feature.
  **UI-state (CI):** active facing/Front-Back derived per mode, Photo↔Video transitions,
  reversible PIP toggle, layout-toggle preserves camera selection.

## Local sandbox verification (this environment)
- Domain logic compiled + executed with a JDK (PyPI `jdk4py`) + Kotlin compiler (embedded in the
  Kotlin Jupyter wheel) against a JUnit-compatible harness: **339/339 pass** after the Iteration 25 revision
  (the harness compiles domain only; `UiOrientationTest` removed, `DetailEnhanceTest` added).
- Framework code (`camera/`, `gl/`, `record/`, `photo/`, `data/PhotoRepository` + `TakeRepository`)
  compile-checked against AOSP `android.jar` (API 35): **0 errors / 132 classes**. Iteration 23 added
  `HeifEncoder` (reflective `HeifWriter`), the RAW/JPEG_R `PhotoCaptureEngine`, gain-map-preserving
  `PhotoProcessor`, coalesced hardware zoom, and the per-camera capability diagnostic.
- Compose UI cannot compile locally (androidx artifacts unreachable); CI is authoritative for it.
  The `CameraUiStateTest` (7 tests) runs on CI and exercises the pure mode-state / PIP-toggle logic.

## On-device smoke checklist (requires a physical phone; camera/GL can't run in CI)
Run on a recent flagship (concurrent + 4K60 capable) AND a mid-range phone (fallback paths).

### Core dual recording
- [ ] REGRESSION (was broken on device): record 10s → BOTH files actually appear and play. The
      encoder input surfaces must be attached after DualRecorder.start() creates them; verify the
      muxers start (files non-zero, playable) and finalize (IS_PENDING cleared) on stop.
- [ ] Single Lens: record 10s → two files appear in `Movies/TwinTake/<project>/`, `_P` is 1080×1920,
      `_L` is 1920×1080; portrait keeps full height, landscape full width (compare framing).
- [ ] Landscape Off → only `_P` file produced.
- [ ] Independent tiers: Portrait 4K + Landscape HD → 2160×3840 + 1920×1080.
- [ ] 24 / 30 / 60 fps reflected in file metadata (ffprobe) and smooth playback.
- [ ] Audio present and in sync in BOTH files; clap test shows aligned spike.
- [ ] Pause/resume → no timestamp jump; total duration excludes paused time.
- [ ] Timelapse 30x → short file, no audio, motion sped up.

### Orientation / framing (batch 4 — was 180° upside-down on device)
- [ ] REGRESSION: portrait preview is upright (scene-top = screen-top) for Rear AND Front — NOT
      upside-down. The renderer reads getTransformMatrix FIRST; if the ST matrix already carries a
      rotation (off-diagonal terms dominate) it adds NO sensor rotation on top; otherwise it applies
      SENSOR_ORIENTATION + LENS_FACING + Display.getRotation(). Front is mirrored. Quad UVs are
      standard 0..1 (no manual 1-v flip).
- [ ] Recorded _P / _L MP4s play upright in the gallery AND third-party players (KEY_ROTATION = 0;
      GL bakes the upright pixels, so no double rotation).
- [ ] Front/Back: back and front each get independent rotation/mirror; both upright.
- [ ] Rotate phone to landscape mid-preview → crop roles swap, files stay upright.
- [ ] Front camera mirror toggle behaves as expected in preview and file.
- [ ] If a phone is still off: Settings → Preview & video rotation (Auto/+90/+180/+270) calibrates it;
      the offset is always added on top (baked or not), preview AND both recordings.
- [ ] Tap the viewfinder to focus there (tap maps through the panel crop + output rotation).

### Viewfinder layout (batch 5 — ContentCam 2-mode PiP/Split)
- [ ] Layout Switcher (right of Record, before Projects) toggles PiP ↔ Split in BOTH camera modes;
      exactly TWO modes (no 3rd swapped/squeezed state). PiP is the default.
- [ ] REGRESSION (was black): toggling PiP ↔ Split is INSTANT with ZERO black frames; the camera never
      restarts (surfaces persist, only re-positioned/resized).
- [ ] REGRESSION (was stretched): 16:9 PiP / Front PiP / split boxes are center-cropped, NOT squashed —
      a circle stays round and vertical lines stay vertical in both 9:16 and 16:9.
- [ ] Single Lens PiP: full-screen 9:16 main + draggable center-cropped 16:9 mini, default middle-right
      above the zoom bar (rounded corners, subtle border, own crosshair/grid, expand icon bottom-right).
- [ ] Single Lens Split: true 9:16 stacked over true 16:9, both live, centered between the bars.
- [ ] Front/Back PiP: full-screen Rear + floating 9:16 Front mini above the bottom controls.
- [ ] Front/Back Split: Back | Front side-by-side 9:16, clean rounded corners, centered.
- [ ] Drag the mini → it moves, clamped so it never covers the zoom pills / Record button.
- [ ] Expand icon (↗↙) switches Mode 1 ↔ Mode 2 (PiP ↔ Split), NOT just re-centering the box.
- [ ] Split panels never overlap the zoom pills / Record button (they live between the bars).

### Aspect / reticle / HUD (batch 7 + batch 8 final — center-crop UV, yellow target, spacing)
- [ ] REGRESSION (was squashed, batches 5/7/8/9): with a SQUARE GRID, the 16:9 PiP mini AND the bottom
      16:9 Stacked Split box show TRUE SQUARES (top/bottom cropped, never flattened) — identical
      proportions to the 9:16 main. Batch 9 renders the 9:16 main content into a 9:16 virtual viewport
      clipped to the 16:9 window (viewport-clip), so it cannot squash on any HAL.
- [ ] Zoom to 30x and 100x → a clearly VISIBLE yellow framing box + center crosshair in the top-right
      wide mini-viewfinder (≥20px, thick edges), smaller at 100x than at 30x — not a tiny invisible dot.
- [ ] Wider 16:9 FOV (batch 10): the 16:9 mini / Split bottom box shows MORE left/right than the 9:16
      (full horizontal sensor view, ContentCam-style), NOT zoomed-in — squares still true squares.
- [ ] Split View (batch 10): the top 9:16 box is taller/larger, filling the space above a full-width 16:9
      bottom box (no empty gap), matching ContentCam's split layout.
- [ ] REGRESSION (batch 11, was squeezed sideways): on a WIDE rectangular grid the 9:16 main shows it WIDE
      with true square cells (left/right cropped, never compressed horizontally). Both 9:16 and 16:9 keep
      true squares; NO weird black corners in either view.
- [ ] REGRESSION (batch 11, was jittery): hold/move the phone → preview is rock-steady with NO micro-jitter
      (hardware OIS+EIS by default). Settings → "Software gyro EIS" is OFF by default; turning it on adds
      software smoothing. On a lens without hardware EIS the software fallback engages automatically.
- [ ] REGRESSION (batch 12, was black left strip): the floating 16:9 PiP mini fills its rounded box
      EDGE-TO-EDGE with live video — no solid black strip on the left (or right/top/bottom), no black
      corner wedges. Same for the 16:9 Split box and the recorded 16:9 file.
- [ ] REGRESSION (batch 12, was black under stab): move/tilt the phone and enable horizon lock → no black
      borders or corners peek into preview or recording at any point; the frame stays slightly
      zoomed/clamped instead. 9:16 + 16:9 still show true squares (proportions unchanged).
- [ ] REGRESSION (audit 13, was frozen): flip to front (or toggle Mirror front) → preview keeps running,
      mirrored correctly; flip back → back preview live. Repeated toggling never freezes the preview.
- [ ] REGRESSION (audit 13, was unresponsive): drag EV/Temp/Tint/ISO/Shutter/Blur dials → value tracks the
      finger continuously AND the image visibly changes (exposure/WB/blur); switching tabs keeps values.
- [ ] Focus (audit 13): Focus tab → AF continuous + tap shows amber ring + long-press locks AE/AF; MF (only
      on capable lenses) near→∞ dial changes focus live; AF↔MF never freezes/restarts the preview.
- [ ] 60fps (audit 13): on a 1080p60-capable phone select HD 60 → recorded file metadata reports ~60fps with
      smooth playback (not duplicated 30); on incapable phones 60 is disabled with a reason.
- [ ] 4K UI (audit 13): record 4K → dragging dials/zoom/layout stays responsive (no sustained UI lag);
      recording frame rate unaffected.
- [ ] Zoom tracker (audit 13): at 15/30/50/100x the yellow rect shrinks proportionally, stays visible with
      dark halo + crosshair, rounded corners, no stretch; matches the actual zoomed region.
- [ ] Reliability (audit 13): rapid start/stop never corrupts a file; recording auto-stops + saves when
      storage is nearly full; pause/resume keeps A/V in sync.
- [ ] AUDIO (iter 14, CRITICAL): record 15s speaking + clap at start/end; play PORTRAIT and LANDSCAPE — both
      contain audible speech, claps aligned with video; ffprobe/MediaInfo shows AAC audio stream, correct
      duration, non-silent samples. Repeat with pause/resume and HD/4K × 24/30/60. (Must LISTEN, not just
      check a track exists.)
- [ ] Dynamic tracker (iter 14): at 15/30/50x the yellow rect shrinks; with zoom fixed, pan/tilt moves the rect
      within the live wide overview (EIS/pan offset); orientation/flip keep it aligned; no distortion.
- [ ] 4K start (iter 14): press Record at 4K → button responds immediately, preview never freezes; logcat
      `TwinTakeRec` total start ms reasonable; compare 1080p30/60 vs 4K30/60.
- [ ] Slider direction (iter 14): drag right on EV/Temp/Tint/ISO/Shutter/Blur/Focus → value increases AND thumb
      moves right; left decreases; displayed value matches the camera output.
- [ ] REGRESSION (was jittery): pan the camera slowly → the live preview glides smoothly with no
      frame-to-frame jitter; hand shake is absorbed; intentional pans are followed (not fought).
- [ ] Zoom to 15x → a crisp YELLOW target rectangle appears centered in the top-right wide-feed mini;
      zoom to 100x → the rectangle is clearly SMALLER (inverse-zoom), with a center target dot.
- [ ] Hand shake → preview AND recording stabilized (gyro EIS warp applied in GL with ~12% overscan),
      no black edges; hardware VIDEO/OIS stabilization active alongside on the CaptureRequest.
- [ ] "14h 8 min left" sits cleanly ABOVE the 1x–100x pills with 8dp spacing, single line, no overlap
      with the buttons or the ruler.
- [ ] The floating 16:9 PiP mini defaults slightly above center (middle-right) and does NOT touch the
      30x/100x pills.

### Camera lifecycle (batch 4 — was crashing on resume/disconnect)
- [ ] REGRESSION: background mid-preview and return → preview resumes with NO "Camera error (3)",
      "CameraDevice was already closed", "Camera disconnected", or "Session has been closed" toasts.
- [ ] Navigate to Settings/Review and back → camera closes while away, re-opens on return.
- [ ] Force a drop (open another camera app, return) → TwinTake auto-reopens on focus (needsReopen).
- [ ] Zoom / manual / tap-focus during teardown never throw (guarded setRepeatingRequest).
- [ ] Cold launch does not double-open the camera (resume only re-opens after a pause/drop).

### Launch stability / crash recovery (batch 6 — was crashing ~1s after launch)
- [ ] REGRESSION: cold launch → preview appears and STAYS UP past the 1-second mark (no bounce to the
      home screen). This was the reported crash at camera preview + OpenGL init.
- [ ] Rapidly toggle PiP ↔ Split and rotate/resize the window → no crash, no black frames (EGL windows
      recreate cleanly; a destroyed surface skips a frame instead of throwing).
- [ ] Start/stop recording in each layout → no crash; both files save and finalize.
- [ ] Deny camera permission → plain "Camera permission needed" message, no SecurityException crash.
- [ ] If any crash recurs: relaunch → a dialog shows the saved stack trace; **Copy** puts it on the
      clipboard; **Dismiss** deletes the file and resumes the camera (init is held until dismissed).
- [ ] Gyro-heavy shake does not jank the UI (sensor events run on a dedicated thread, not main).
- [ ] REGRESSION (was SecurityException at GyroStabilizer.start): launch + stabilize on Android 12+ →
      no crash; HIGH_SAMPLING_RATE_SENSORS is declared, and if a ROM denies high-rate sampling the gyro
      falls back to SENSOR_DELAY_GAME (~50 Hz) with EIS still visibly working.

### Zoom (batch 5 — compact bar + tracker placement)
- [ ] Dial + pinch + presets smoothly reach 100x via CONTROL_ZOOM_RATIO (SCALER_CROP_REGION on <API30).
- [ ] Remaining-time text ("14h 10 min left") sits cleanly ABOVE the zoom pills — no overlap with ticks.
- [ ] Zoom bar compact by default (pills only); the fine tick ruler auto-shows while scrubbing/pinching
      and auto-hides ~2s after the last change.
- [ ] Zoom mini viewfinder appears at >=15x in the UPPER-RIGHT (1x wide feed + live amber reticle,
      GL-drawn, preview only — never recorded), clear of the top bar and the middle-right 16:9 PiP.
- [ ] Ultrawide 0.5x available only on devices reporting zoomMin<1.
- [ ] Zoom-lock toggle reduces shake at 50x+ (larger crop margin).

### Stabilization (batch 5 — preview + recordings, up to 4K60)
- [ ] REGRESSION (was shaky): hand shake / micro-jitter visibly reduced in BOTH the live preview AND the
      recorded video; intentional pans stay smooth; no black edges from the warp.
- [ ] Zoomed framing (10x–100x) stays steady; damping increases with zoom. Ultra stabilisation toggle
      smooths harder. Horizon line stays level within ±15°.
- [ ] Hardware: PREVIEW_STABILIZATION (API33+) stabilizes the GL-fed stream (viewfinder + recording);
      else video ON + OIS (when supported), capability-gated so they don't disable each other.
- [ ] Active at 4K60 on supported devices; where the HAL can't stabilize 4K60 it reports OFF and the
      gyro EIS (FASTEST gyro + rotation-vector complementary filter, ~12% overscan) keeps footage steady.
- [ ] FPS locked: ffprobe shows constant frame rate; no low-light FPS drop (AE_TARGET_FPS_RANGE fixed).
- [ ] Level indicator turns green at ≤1° roll.

### Manual controls
- [ ] Compact tab bar (EV | Temp | Tint | ISO | Shutter | Blur) + ONE active dial + Reset all;
      most of the live viewfinder stays visible while adjusting.
- [ ] Each dial visibly changes the image in real time (AE comp / WB gains / ISO / shutter via the
      Camera2 repeating request; blur via the shader). Reset all restores auto.
- [ ] Temp/Tint disabled with a note without MANUAL_POST_PROCESSING; ISO/Shutter without MANUAL_SENSOR.
- [ ] Tap to focus; tap-and-hold locks AE/AF (yellow "AE/AF LOCK" badge at viewfinder top), hold again
      to release.

### Concurrent Front/Back
- [ ] On a supporting device: two upright 9:16 files (Back `_P` + Front `_L`), HD/30 forced,
      shown side by side in the viewfinder and in review (labels Back / Front). Both record even
      if the landscape output was switched off in Single Lens mode.
- [ ] On a non-supporting device: mode disabled with a plain reason; Single Lens still works.

### HUD / thermal / storage
- [ ] RES/FPS pill + format drawer; unsupported options disabled with reasons.
- [ ] Remaining-time estimate ("20h 23 min") floats above the bottom bar; updates with format changes;
      matches free space ballpark. In PiP it overlays the full-screen preview without shrinking it.
- [ ] Audio meter pulses red on clipping (shout test).
- [ ] Thermal: NO banner on cold launch (8s grace) or at NONE/LIGHT/MODERATE. Banner only at SEVERE;
      quality downgrades at CRITICAL; EMERGENCY while recording → safe-stop with finalized files.

### Review / trim / export
- [ ] Auto-review opens side-by-side; synced scrubber; play/pause both.
- [ ] Trim range → "Trim & save" writes lossless trimmed files to Gallery; originals preserved.
- [ ] Save-to-Gallery off → files in app dir; "Save originals" exports them.

### Settings persistence
- [ ] All toggles/selectors persist across app restarts; theme applies to Settings only.
- [ ] Keep-manual-controls restores dials next session; off resets them.

## Iteration 15 device checklist (all [needs device] — no device in this sandbox)

### P1 autofocus / close focus
- [ ] Tap a close subject (text at 5/10/15–20/30 cm): focus locks on the tapped spot, no constant
      hunting; compare focus time + success rate vs the stock camera. Repeat at 1 m and distant.
- [ ] Tap near frame edges and at 5×/15×/30× zoom: the focus ring lands where tapped (mapping uses
      the live crop, not the file crop). Long-press AE/AF lock still holds; manual focus still works.
- [ ] Confirm the physical close-focus limit honestly (fixed-focus lens can't focus close; digital
      zoom does not improve minimum focus distance).

### P2 playback lifecycle
- [ ] While playing / paused / buffering, press Back to camera: audio + video stop immediately,
      camera resumes, no lingering player. Repeat navigation 10×; reopen the same take cleanly.
- [ ] Background the app during review: playback pauses; resume returns paused (no surprise audio).

### P3 4K startup (capture `adb logcat -s TwinTakeRec`)
- [ ] Record 1080p30 / 1080p60 / 4K30 / 4K60. ffprobe/MediaInfo the first 5 s frame-by-frame and
      compare with the middle: continuous motion from frame 1, no fast-forward/skip, correct duration.
- [ ] Logs show `first video ptsUs` (origin shift), `preStartDrops`, `audioLeadDrops`, monotonic
      `dUs` intervals. Confirm audio stays synced after the origin shift.

### P4 duplicate audio
- [ ] Open a dual take in review: exactly ONE audible stream (no overlapping/echo audio). Inspect the
      MP4s independently (one AAC track each). Test portrait+landscape, switching, reopen, headphones
      + speakers. Recording audio is unchanged (record a take and listen).

### P5 zoom guide map
- [ ] At 5/10/15/30/50/100×: a wide overview appears upper-right with a yellow box that shrinks with
      zoom and MOVES with pans/tilts (real framing, not a centered box). Rotate / switch camera /
      toggle stabilization: the box stays correct. The overview is the real wide scene.

### P6 level
- [ ] Compare to a trusted level reference in portrait AND landscape; 90°/180° transitions read
      correctly; no jumps when pointing up/down (shows "—"); smooth intentional rotation; numeric
      angle matches; green at level.

### P7 clipping
- [ ] PiP mini over the live main preview: rounded corners reveal the main preview (no black wedges).
      Split panels: clean rounded corners. No stretching/content loss; circles stay circular. Verify
      no black frames on PiP/Split toggle (TextureView mini).

### P8 resizable PiP
- [ ] Pinch the mini to resize (aspect preserved), single-finger drag to move, double-tap to reset.
      Stays on-screen, never covers zoom bar/Record. Size+position persist across mode + orientation.

### P9 independent Front/Back aspects
- [ ] Cycle the aspect pill: Back 9:16·Front 16:9 and Back 16:9·Front 9:16, in PiP AND Split, both
      orientations. Neither camera distorts the other. Recorded files keep their configured format.

### P10 genuine 1080p60
- [ ] On a 60 fps-capable phone: 1080p60 is offered; the MP4 reports true 60 fps (ffprobe), sustained
      rate, no duplicated 30 fps frames, audio synced. On a non-capable phone: honest 30 fps fallback
      with a reason; 4K60/dual-4K60 never advertised unless supported.

### P11 regression
- [ ] Mic audio + A/V sync, both audio tracks, manual responsiveness + slider direction, manual focus,
      mirror preview, 4K UI responsiveness, zoom controls, PiP/Split switching, lifecycle, orientation,
      finalization — all still work. Recording and playback audio remain independent.

## Iteration 16 device checklist (all [needs device] — no device in this sandbox)

> Iteration 16 re-investigates the 4K opening from scratch (does NOT trust the Iter-15 PTS-offset
> hypothesis), rebuilds the zoom guide map as a dedicated floating GL window, and fixes the black
> rounded corners at the GL/composition level. **Green CI (153 tests) is NOT acceptance** — every
> item below must pass on a physical phone before Iteration 16 is declared complete.

### P1 4K recording opening (capture `adb logcat -s TwinTakeRec`)
- [ ] **Moving-object start test:** point at a moving object (a person walking, a clock's second hand,
      a swinging pendulum) and press Record IMMEDIATELY. Play the file frame-by-frame: motion must be
      continuous from frame 1 — no fast-forward, no skipped opening, no freeze then jump.
- [ ] Record **1080p30 vs 4K30** (and 1080p60 / 4K60 if supported), 10 s each. `ffprobe` the first 5 s,
      the middle, and the last 5 s. Compare actual vs expected frame count (10 s @30 fps ≈ 300). Report
      genuine drops; do NOT accept a shortened take that hides a lost opening.
- [ ] Logs to read and record in the audit:
      `REC start …` (config + startNs), `first video frame delayMs=…` (record-button → first encodable
      frame; should be ≈1 frame period, NOT seconds), `v#1..90 … dUs=…` + `first90 intervals … irregular=…`,
      `encoder first out … sinceDrainMs=…` (warmup), `first video ptsUs=… (origin shift)`,
      `audio start …` + `first audio ptsUs=…`, `muxer.stop … audioLeadDrops=…`,
      `REC stop durationMs=… videoFrames=… expected~… glConsumed=… glDropped=…`.
- [ ] **Acceptance:** `first video frame delayMs` small, `glDropped` ≈ 0 over the take, `videoFrames` ≈
      `expected`, `audioLeadDrops` ≈ 0 (no silent trimming of a real opening), A/V in sync, correct
      duration. If drops persist at 4K, record the numbers — the fix is NOT proven and must be revisited.
- [ ] Confirm the low-latency encoder keys did not regress 1080p quality/sync or audio.

### P2 zoom guide map (rebuilt)
- [ ] At ≥15× a compact rounded floating **wide overview** appears (default upper-left), large enough
      to recognize landmarks, with a **prominent yellow rectangle** (dark outline) + small center target.
      No dominating grid, no black corners.
- [ ] The yellow rectangle **shrinks/expands with zoom** and **moves with the real crop**: pan/tilt the
      phone — the scene moves under the rectangle (the rectangle reflects the actual framing, NOT an
      invented gyro offset). Verify at 30/50/100× the rectangle stays aligned with what the main view shows.
- [ ] The overview is genuinely WIDE (the whole scene), not the zoomed crop. Rotate portrait↔landscape
      and switch cameras: overview + rectangle stay correct; the map hides in Front/Back.
- [ ] **Tap the overview** on a landmark: the digital crop recenters there (animated, WYSIWYG — the
      recorded crop matches). **Drag** the map to reposition; **double-tap** resets; **expand icon**
      enlarges. The map never covers the zoom bar/Record and never overlaps the PiP mini by default.
- [ ] No recording drops / encoder latency / session restarts when the map appears, expands, or is tapped.

### P3 black corners (GL rounding)
- [ ] **Single Lens + Front/Back × PiP + Split × 9:16/16:9 × portrait/landscape × resized PiP:** every
      rounded floating window's corners reveal the **main feed**, never black wedges/rectangles.
      Specifically re-test the two failing screenshots: 38× HD60 PiP, and 4K30 1× 16:9 mini.
- [ ] No black frames on camera switch, layout toggle, resize, or during recording. Confirm the main
      SurfaceView stays low-latency (the mini/map are TextureViews; measure any added latency).

### P4 interface / regression
- [ ] Map not obscured by PiP; consistent clipping; yellow rect visible at extreme zoom; maximum main
      viewfinder space; sane orientation layouts; no decorative grid/blur/glass added.
- [ ] Mic audio + A/V sync, manual controls, autofocus, dual-output, mirror preview, zoom, PiP/Split,
      lifecycle, orientation, finalization — all still work (no regressions from the GL/encoder changes).

## Iteration 17 device checklist (all [needs device] — no device in this sandbox)

> Iteration 17 adds the liquid-glass design language, the curved arc zoom ruler, the Samsung-style zoom
> map, the iOS-style Photographic Styles tuner, and a pro-camera icon language, plus a 4K encoder
> warm-up improvement. **Green CI (168 tests) is NOT acceptance** — verify on a physical phone.

### 4K recording (continued)
- [ ] Repeat the Iter-16 P1 moving-object start test at 4K30/4K60. `adb logcat -s TwinTakeRec`:
      `first video frame delayMs` should now be ≈1 frame period (the immediate sync-frame request +
      `KEY_OPERATING_RATE` target the warm-up). `glDropped` ≈ 0, `videoFrames ≈ expected`, A/V in sync.
- [ ] If 4K STILL drops/fast-forwards, capture the full log set + ffprobe first/middle/last 5 s and
      report the numbers — the fix is not proven and must be revisited with that data.

### Zoom UI (Samsung map + arc ruler)
- [ ] At ≥15×: floating wide overview with a WHITE framing rectangle + thin quadrant grid + hand icon;
      rect shrinks with zoom and moves with the real crop; tap-to-recenter / drag / expand still work.
- [ ] Curved arc ruler scrubs zoom smoothly (right = in), red indicator rides the arc; glass preset row
      jumps; glass zoom-value pill shows e.g. "30.0x". No overlap with Record / map.

### Photographic Styles
- [ ] Open the palette button: glass tuner with 2D dot pad + undertone slider + presets. Dragging the
      pad / slider and switching presets visibly grades the LIVE preview AND the recording (WYSIWYG).
      Standard + centered pad + 0 undertone = neutral (no change). Mono = black & white. Grade persists
      across record start/stop; no frame drops or encoder restarts when adjusting.

### Liquid glass / icons / regression
- [ ] Glass panels (zoom pill, manual drawer, styles sheet) read as translucent glass over the live
      preview; bracket viewfinder corners visible; no readability loss on bright scenes.
- [ ] Mic/A/V sync, manual controls, AF, dual output, PiP/Split, orientation, lifecycle, finalization —
      all still work (no regression from the GL grade / UI changes).

## Iteration 18 device checklist (all [needs device] — no device in this sandbox)

### 4K fast-path
- [ ] Record 4K30/4K60 moving-object start test. **Compare the RECORDING orientation/framing to the live
      preview** (the FBO path affects encoders only; a flip/crop bug would show in the file, not preview).
      Both 9:16 and 16:9 files must match the preview (upright, correct crop, graded).
- [ ] `adb logcat -s TwinTakeRec`: `first video frame delayMs` ≈ 1 period, `glDropped ≈ 0`,
      `videoFrames ≈ expected`, A/V sync. If still dropping, capture logs + ffprobe and report — next step
      is the shared-context encoder thread.
- [ ] Confirm pressing Record no longer stalls/freezes the live preview (previews draw before encoders).

### Compact UI
- [ ] Top bar shows small resolution + fps badges (not a wide pill); tapping opens the format drawer.
- [ ] Styles tuner is compact (small pad + thin slider + preset strip), sits low, does not cover the
      viewfinder; grade still WYSIWYG (preview + recording).
- [ ] Zoom ring MOVES under a fixed centre indicator; haptic tick on major crossings; drag left = zoom in;
      presets/pinch still work and stay aligned with the map rectangle.

### Regression
- [ ] Mic/A/V sync, manual controls, AF, dual output, PiP/Split, orientation, lifecycle, finalization,
      rounded corners (no black), guide map tracking — all still work.

## Iteration 19 device checklist (all [needs device])
- [ ] **Settings icon fully visible** in the top bar alongside flash/teleprompter/timelapse/flip/styles on
      your device width (portrait + landscape). No icon clipped; all tappable.
- [ ] Top-bar badges (res + fps) compact; tapping opens the format drawer.
- [ ] Glass pills/drawers/toggles readable over bright AND dark scenes; top/bottom scrims not too heavy.
- [ ] Regression: recording, styles, zoom ring, map, PiP/Split, lifecycle all still work.

## Iteration 20 device checklist (all [needs device]) — squeezed/soft recordings
- [ ] Record **single-lens back** 4K + HD: playback is upright, **undistorted** (a square object stays
      square), and visibly **sharper** than Iter-19. Check both the 9:16 and 16:9 files.
- [ ] Record **Front/Back**: the front (2nd) file is no longer stretched/squeezed — faces keep natural
      proportions. (This was the UV-scale-crop bug; now viewport-clip.)
- [ ] `adb logcat -s TwinTakeRec`: the **"ENC geom"** line shows `stream=3840x2880` (or larger) for 4K,
      `portrait=2160x3840`, `landscape=3840x2160`, and a sensible `fullAspect`. If `fullAspect` looks wrong
      for the orientation, report it (that would pinpoint a residual aspect bug).
- [ ] 4K timing still OK: `first video frame delayMs` ≈ 1 period, `glDropped ≈ 0`, `videoFrames ≈ expected`.
      **If drops returned after the FBO removal, capture the log** — next step is the encoder thread.
- [ ] Baseline sharpen looks natural (not haloed/over-sharpened), especially in low light.
- [ ] Regression: styles WYSIWYG, zoom ring + haptics, guide map, PiP/Split, rounded corners (no black),
      A/V sync, lifecycle, finalization — all still work.

## Iteration 23 device checklist — OPPO K13 Turbo Pro 5G (CPH2731), Android 16 / ColorOS 16
All **[needs device]**. A green build is NOT verification. Capture `adb logcat` and inspect files with
ExifTool / MediaInfo. The capability report is at **Settings → Developer → Camera diagnostics** and
`Android/data/com.twintake.camera/files/camera-diagnostic.txt`.

### P0 — RAW / HEIC / Ultra HDR (independent)
- [ ] Open the diagnostic screen: confirm per-camera RAW support + sizes, HEIC sizes, JPEG_R/Ultra HDR,
      DR profiles, sensor/exposure/ISO/AF/focus/flash. Note exactly what the ColorOS HAL exposes.
- [ ] **RAW/DNG:** enable RAW on a camera that exposes it → capture → a `.dng` appears in review/gallery.
      ExifTool shows genuine RAW sensor data + real metadata (not a JPEG renamed). RAW+JPEG from the
      same shutter. On a camera without RAW, the toggle is disabled with the honest reason.
- [ ] **HEIC/HEIF:** select HEIC → capture → file is a **valid HEIF container** (MediaInfo `HEIF`/`heic`),
      correct dimensions/EXIF/orientation, opens in gallery + share. If native HEIC is absent but a HEVC
      encoder exists, the label reads **"HEIF (software)"** and the file is real software HEIF. If neither
      exists, it saves **JPEG (.jpg)** honestly — never a renamed JPEG.
- [ ] **Ultra HDR:** select Ultra HDR on a JPEG_R-capable camera → capture → ExifTool/MediaInfo shows a
      **valid gain map** (`hdrgm:` XMP / MPF). Apply a Style + dual-aspect crop → the gain map survives.
      Never a filename-only "Ultra HDR" or silent plain-JPEG downgrade.
- [ ] **Independence:** a RAW failure must NOT disable HEIC or Ultra HDR (and vice versa). Each option's
      status + reason is accurate per camera (front vs rear).

### P1 — Dynamic zoom guide
- [ ] Guide appears at ~2× and animates continuously through 5/10/30/100×; rectangle shrinks with zoom,
      stays inside the overview, keeps a minimum visible size at extreme zoom.
- [ ] The rectangle matches the **actual captured framing** (compare a still to the map): sensor crop +
      hardware/digital zoom + GL + EIS + rotation + front mirror. No fake centered box, no gyro drift.
- [ ] Drag inside the map pans the real crop; tap recenters; double-tap resets; hand handle moves the
      window; expand/collapse works. Rounded corners, no black wedges, live zoom readout legible at 100×.

### P2 — Camera state separation
- [ ] Video Single → Photo: Photo uses its own (rear) camera, not the video facing.
- [ ] Video Front/Back → Photo: Photo is NOT front and NOT dual; it uses the photo-selected camera.
- [ ] Photo Front → Video F/B and Photo Rear → Video F/B: video restores its own Front/Back config.
- [ ] Repeated switching, switching during preview init, and switching after review: no leakage, no crash.

### P3 — Zoom smoothness (measure, don't claim)
- [ ] Pinch + slider + presets (1/2/5/10/30/100×) are smooth in Photo AND Video — no jumps, resets,
      thumb jitter, or snapping through intermediates. Capture `RenderThread.frameStats` (frame timing)
      and camera-request rate: hardware crop updates are coalesced (~30/s max), not one per pointer event.
- [ ] Smooth at 4K, 1080p60, Photo, guide map, and Front/Back. Lens switches keep hysteresis (no flicker).

### P4 — PIP re-enable
- [ ] Photo PIP → Split → PIP repeatedly (10+): always returns, no app restart, no camera reopen, no loss
      of camera/zoom/settings, no black/stale preview. Survives rotation, review return, Photo/Video
      switch, background/foreground, camera switch.

### P5 — Regression
- [ ] Video: 4K, 1080p60, audio+sync, Front/Back, manual, AF/MF, zoom, guide, stabilization, horizon,
      review, export — all still work (capture `TwinTakeRec` / `ENC geom`).
- [ ] Photo: full-res dual-aspect, P/L, review, manual, flash, timer, Styles, projects, export, camera
      switching — all still work.

## Known limits to confirm are graceful (not crashes)
- MP4 after process crash → orphaned pending items cleaned on next launch (no corrupt gallery file).
- 4K60 dual-encode on weak SoCs → disabled combo with reason, never a hard failure.

## Iteration 24 device checklist — orientation, geometry & adaptive UI (all [needs device])

> No device/emulator in this sandbox. **Green CI (346 tests) is NOT acceptance** for camera/GL behavior.
> Full procedures + the isotropy proof are in [`AUDIT-ORIENTATION-01.md`](AUDIT-ORIENTATION-01.md). Verify
> the **saved photo and encoded video**, not just the preview. Target: OPPO CPH2731, Android 16.

### Geometry calibration (P8)
- [ ] Square target at 1×, centered: saved-photo side ratio 1.00 ± 0.01 in portrait + both landscapes,
      horizon lock ON and OFF (the new roll math is provably isotropic; this confirms renderer wiring).
- [ ] Horizon-line test, lock ON: tilt +5°/+15°/−5°/−15° → saved horizon stays level (±1°), no squeeze.
- [ ] Same 5°/15° sequence in landscape-left AND landscape-right. Record before/after only if captured.
- [ ] Lock OFF: level bubble moves but the image does NOT rotate; no distortion at any tilt.
- [ ] Near-45° jiggle ±3°: upright does not snap 90° (hysteresis); deliberate >55° rotation switches promptly.

### Orientation correctness (P1/P3)
- [ ] Preview upright in all 4 device uprights, rear + front; front mirror correct; no double rotation.
- [ ] Photo in all 4 uprights × rear/front: correct dimensions, EXIF NORMAL, no double rotate/mirror.
- [ ] Photo all lenses (50MP wide, mono) + formats (JPEG/HEIC/RAW/Ultra HDR): orientation correct.
- [ ] Video 4K30 + 1080p60, portrait + landscape files: upright, no squeeze, audio in sync.
- [ ] Front/Back concurrent: both feeds upright, no squeeze.

### Adaptive UI (P4/P5/P6)
- [ ] Portrait: existing hierarchy intact, large viewfinder, no overlap/clipping.
- [ ] Landscape-left + landscape-right: left context rail / max center preview / right control rail;
      both rails scroll on short windows; nothing clipped; sliders not compressed.
- [ ] Manual panel opens as a left side panel in landscape; EV/ISO/shutter/temp/tint/focus/blur values
      survive rotation.
- [ ] PIP + guide: drag/resize, then rotate → windows reposition without clipping or reset; guide shows
      the real crop; PIP main is 9:16 upright / 16:9 sideways.
- [ ] Foldable/tablet (if available): expanded rails, cutouts/insets respected.

### Lifecycle (P7)
- [ ] Rotate (and slight tilt) does NOT reopen the camera — logcat shows no `CameraEngine.open` on rotation;
      no black frames; zoom/manual/PIP/guide/layout preserved.
- [ ] Rotate DURING recording: encoder size unchanged, no restart, file plays upright; orientation policy
      preserved.

### Regression (P12) + stock-camera comparison (P11)
- [ ] All Iter-23 photo + video features intact; zoom smooth (no jitter/lag reintroduced).
- [ ] Compare color/exposure/framing vs the stock camera in portrait + both landscapes.

## Iteration 25 device checklist (CPH2731 — all [needs device]; no device in this sandbox)

Nothing here is a claimed result; it is the protocol to run on the OPPO K13 Turbo Pro. Record numbers and
screenshots in `AUDIT-25.md` only after measuring.

### Horizon Lock (P1)
- Select Off / Standard / Horizon Lock; confirm the TopBar badge matches and persists (incl. while recording),
  and the mode is never silently reset.
- Record + inspect the SAVED file: gradual 90/180/270/360° roll, upside-down, walking, running, fast/slow
  rotation, stationary, low light, each res/fps, long duration, camera interruption/recovery.
- Measure horizon deviation (°), latency, crop %, frame drops, output resolution, thermal/battery. Confirm no
  black corners/squeeze, no double-correction with hardware EIS, and Standard/Off behave exactly as before.

### Portrait lock (P2 — auto-rotation removed by request)
- Physically turn the phone through portrait / landscape-left / landscape-right / upside-down: the UI must stay
  portrait (no icon spin, no landscape reflow, no layout flip).
- Confirm preview, photos and recordings stay upright in portrait; the `rotationOffset` calibration still corrects
  a sideways HAL; Horizon Lock still levels; PiP/Split + guide map lay out correctly in the portrait window.

### Multi-frame zoom enhancement (P3)
- Off / Auto / Enhanced at 2/5/10/30×, static vs moving subjects, bright vs low light. Inspect original-vs-
  enhanced at equal display size for real detail gain vs artifacts/ghosting (no invented texture).
- Verify the full-res original is preserved with EXIF; measure burst latency, processing time, peak RAM,
  thermal/battery; confirm cancellation + graceful fallback; test JPEG/HEIC/Ultra HDR/RAW gating (burst only
  for JPEG, rear, crop fits budget). Moving subjects must be skipped or kept as original (no ghosting).
- Confirm the burst captures the **full sensor** (not a HAL-zoomed JPEG) and the zoom is a software crop — this
  is what gives MFSR real detail. **Auto gate:** enhancement engages only when the cropped region fits the
  ≤1400px working budget (≈≥3× on a 4096-px sensor); at 1.5–2.9× Auto is a deliberate no-op, so compare at 5×+
  where the gain is expected. Enhanced forces the detail stage regardless.
