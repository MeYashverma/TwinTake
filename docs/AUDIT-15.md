# TwinTake — Iteration 15 Audit & Delivery

**Camera Intelligence, Playback Lifecycle, Recording Stability & Advanced Viewfinder**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `ac5c009` · PR **#2 (OPEN, not merged)**

> **Verification status — read first.** This sandbox has **no Android device or emulator** and no
> Android SDK/Gradle (dl.google.com is unreachable). Everything below is verified by (a) local
> Kotlin compilation of the `domain/camera/gl/record` modules, (b) **149** pure-domain unit tests,
> and (c) CI (authoritative for the `ui/` + `data/` layers and the APK). **No physical-device
> verification was performed this iteration.** Every hardware-dependent claim is marked
> **[needs device]**. Green CI ≠ done. The user's Iteration-14 device feedback (mic + sliders fixed;
> 4K startup + tracker still broken) is the starting point, not a re-verification.

---

## Phase A — root causes (research before code)

| # | Symptom | Root cause found in code |
|---|---------|--------------------------|
| P1 | Poor close focus, hunting | `CameraEngine.tapFocus` left `CONTROL_AF_TRIGGER_START` in the **repeating** request → AF re-triggered every frame (constant hunting). Tap mapping used the **file** crop (`portraitCrop`) and ignored digital zoom + EIS warp, so taps at zoom/edges focused the wrong spot. |
| P2 | Playback continues in background | `ReviewViewModel` released players only on a new `load()` key or `onCleared()`; nothing stopped them when the review screen left composition. `isLooping=true` + a forever ticker. |
| P3 | First 2–3 s of 4K fast-forwarded **in the file** | At 4K the encoder lags/drops its first frames during warmup, so the **first muxed video PTS is large** while audio started near the GL origin → an initial A/V offset players render as fast-forward/skip. The Iter-14 off-main init move could not fix this (it is in the timestamp path). Duplicate/non-monotonic startup sensor timestamps compounded it. |
| P4 | Duplicate audio in review | `load()` created **two** `MediaPlayer`s and `togglePlay()` called `.start()` on **both** → the same scene audio played twice. Each MP4 has one valid AAC track; the duplication is playback-side. |
| P5 | Tracker not real positional tracking | Iter-14 drew a `1/zoom` box centered at `0.5 + smoothWarpDx/Dy` — an **invented gyro offset**, not the real crop. |
| P6 | Level inaccurate / jumps | Level used `SensorManager.getOrientation()[2]` (gimbal-locks when the phone points up/down) with **no display-rotation remap** (landscape read ~90° off). |
| P7 | Black hard corners under rounded preview | `PreviewFrame` painted **black corner slivers over** the SurfaceView. For the PiP mini floating over the live main preview, those slivers are black wedges over content. |
| P8 | PiP not resizable | Mini was draggable only; no resize, no persistence, no bounds. |
| P9 | Front/Back aspects locked | Front/Back forced both panels 9:16; no independent assignment. |
| P10 | 1080p60 falsely denied | `maxFpsBySize` probed only `sizes.take(12)`; `streamFpsCaps` checked only the **largest** qualifying size (a 30 fps 4:3 buffer) instead of any 60 fps 1080p buffer. |

---

## Phase B — fixes

### P1 · Autofocus & close focus  `[needs device]`
- `tapFocus` now sends a **one-shot** `AF_TRIGGER_START` via `session.capture(...)`, then returns the
  repeating request to `AF_TRIGGER_IDLE`. AF settles instead of re-scanning every frame.
- Skips re-triggering while `CONTROL_AF_STATE` is `ACTIVE_SCAN`/`PASSIVE_SCAN` (no focus pumping).
- Respects `CONTROL_MAX_REGIONS_AF` (new probe field); only sets AF/AE regions when `> 0`.
- Tap-to-focus maps through `GuideMap.tapToSensor` — the **exact live sampler chain** (digital zoom,
  EIS warp, roll, guard inset, cover-clip + overscan, and the shader's effective rotation incl.
  baked-rotation HALs via `RenderThread.backBakedRotation`). The real panel aspect is passed in, so
  the mapping is correct in PiP/Split/full-screen and at any zoom.
- AE/AF lock (long-press) and manual focus are unchanged and still work.

**Close-focus physical limits (honest):** the app uses the lens's native AF and never fakes macro.
The minimum focus distance is `LENS_INFO_MINIMUM_FOCUS_DISTANCE` (diopters); a fixed-focus lens
(`0`) cannot focus close at all. **Digital zoom does not change minimum focus distance.** On logical
multi-lens cameras, `CONTROL_ZOOM_RATIO` may engage a shorter-min-focus physical lens automatically;
the app does not force a lens switch it cannot confirm. Expected device test: text at 5 / 10 /
15–20 / 30 cm / 1 m / distant, recording focus time, hunting and success rate vs the stock camera.

### P2 · Playback lifecycle  `[needs device]`
- `ReviewViewModel.pausePlayback()` (app backgrounded) and `stopAndRelease()` (screen leaves
  composition): cancel the ticker, pause + release **both** players, detach surfaces, reset
  `loadedKey` so reopening reloads cleanly.
- `ReviewScreen` adds a `LifecycleEventObserver` (`ON_PAUSE → pausePlayback`) and a
  `DisposableEffect` `onDispose → stopAndRelease`. **Navigation is unchanged.**
- Expected device test: playing / paused / buffering, then back to camera → audio + video stop
  immediately, camera resumes, no lingering session; repeated navigation; reopen.

### P3 · 4K startup timing  `[needs device]`
**Fix = re-anchor the shared origin to the first valid video frame; align audio; never discard real
motion or stretch timestamps.**
- `Muxer` uses `PtsAnchor` (pure, tested): the first **video** sample actually written defines the
  origin; every sample (video *and* audio) is shifted by that constant. The file begins at PTS 0 on
  the first real frame with audio aligned; audio lead-in before the first picture is trimmed. A
  constant shift preserves frame intervals, real-time motion and duration.
- `DualRecorder.pts()`: strictly-monotonic PTS guard (a duplicate/backwards startup timestamp is
  nudged +1 µs, never non-increasing) + first-90-frame instrumentation.
- GL side: `RenderThread.beginRecording()` attaches the encoder windows **and** sets the clock in one
  GL-thread message; the clock only advances when an encoder window is valid, so `t0` = the first
  frame that can really be encoded (not one consumed while surfaces were attaching).
- `VideoEncoder` marks the video track and logs first-output PTS / keyframe / latency.

**Mandatory instrumentation (logcat tag `TwinTakeRec`):** per-frame `v#N ts=… ptsUs=… dUs=…`
(first 90 frames ≈ 1.5–3 s), `encoder first out ptsUs=… key=… sinceDrainMs=…`,
`muxer.start tracks=…`, `first video ptsUs=… (origin shift); preStartDrops=…`,
`first muxed video ptsUs=… keyframe=…`, `muxer.stop anchorUs=… preStartDrops=… audioLeadDrops=…`.

**Before / after frame-timestamp analysis.** The mechanism is established from the code; the actual
numbers must come from a device. The schematic below is **illustrative, not measured**:

```
BEFORE (4K warmup drops/lags first frames; origin = first GL frame):
  video written:  PTS 2500ms, 2533, 2566, ...   (first ~2.5s of frames never muxed)
  audio written:  PTS    0ms,   21,   42, ...   (stamped from the GL origin)
  => container has 0–2.5s of audio with no picture; players fast-forward/skip the opening.

AFTER (origin re-anchored to first WRITTEN video frame = 2500ms):
  video written:  PTS    0ms,   33,   66, ...   (2500 subtracted)
  audio written:  PTS    0ms,   21,   42, ...   (audio < 2500ms trimmed; rest shifted by 2500)
  => file starts at the first real frame, A/V aligned, intervals unchanged, correct duration.
```

Device verification required: record 1080p30 / 1080p60 / 4K30 / 4K60, then `ffprobe`/MediaInfo the
first 5 s frame-by-frame and compare with the middle (continuous motion from frame 1, no gap, no
compression). Capture `adb logcat -s TwinTakeRec` for the real `anchorUs` / drop counts.

### P4 · Duplicate review audio  `[needs device]`
- The secondary (landscape/front) player is created **muted** (`setVolume(0,0)`); only the primary
  take is audible. Exactly one audible stream per opened video. Both files carry the same scene
  audio, so muting the duplicate is correct.
- **The recording audio pipeline (`AudioCapture`) was not touched.** Inspect the MP4s independently
  (one AAC track each) to confirm the duplication is playback-side. Device test: portrait + landscape,
  switching, back to camera, reopen, headphones + speakers.

### P5 · Samsung-style zoom guide map  `[needs device]`
- `GuideMap.effectiveCrop` computes the yellow rectangle from the **real sampler chain**: guard inset
  → digital zoom (`glScale`) → EIS warp → horizon roll (AABB) → cover-clip (window aspect + overscan)
  → overview cover-fit. It **shrinks with zoom and moves with the actual framing shift** — no centered
  `1/zoom` box, no invented gyro position.
- **The wide overview is genuine:** while the map is active (≥15×) the ViewModel pins hardware zoom at
  its minimum and carries the zoom digitally on the **same** texture, so the inset is the widest live
  feed. No second stream was needed (proven from the code path); the recording pipeline is untouched.
- The rejected `ZoomModel.trackerRect` (centered `1/zoom` + warp center) and its test were removed.
- A 4 px legibility floor keeps the box visible at 100×; the crosshair marks the true center. The
  rectangle is preview-only and never recorded. **Zoom Lock is not claimed** — a yellow border is not
  stabilization.
- Device test: 5 / 10 / 15 / 30 / 50 / 100×, pans / tilts / moving subject, rotate, camera switch,
  stabilization toggle — the box must track the real framing.

### P6 · Horizontal level  `[needs device]`
- `LevelMath.rollFromRotationMatrix` derives roll from the **gravity projection** onto the screen
  plane (`atan2(-R[6], R[7])`) — robust at every pitch, no `getOrientation` gimbal lock. Returns
  `null` near face-up/down (roll physically undefined → faint dashed line + "—", no false level).
- `LevelMath.forDisplay` remaps to the upright UI orientation (`quarterTurns*90 + displayRotation`)
  so portrait **and** landscape read 0 when level. Angle-wrapping low-pass (τ≈0.08 s) smooths jitter
  without lagging intentional rotation and never jumps at ±180.
- Numeric angle readout under the bubble line; green at level. **Kept independent of the EIS warp.**
- Device test: compare to a trusted level reference in portrait + landscape, 90°/180° transitions.
  The remap sign convention should be confirmed on device (the existing `rotationOffset` calibration
  applies to the preview; the level remap uses the same orientation inputs).

### P7 · Rounded-corner clipping  `[needs device]`
- The PiP mini / Split panel B is now a **TextureView** clipped to a rounded outline
  (`clipToOutline` + `ViewOutlineProvider`). TextureView composites within the view hierarchy, so the
  clip is **real content clipping**: the mini's corners reveal the main preview behind it instead of
  black wedges. `PreviewFrame` strokes border-only for it (`fillCorners=false`).
- The main view (slot A) stays a **SurfaceView** for lowest latency; in Split it sits on the black
  stage where corner slivers are correct. The GL pipeline, encoders and audio are unchanged.
- **Tradeoff:** TextureView has slightly higher preview latency than SurfaceView and must be
  device-verified for black-frames on PiP/Split toggle (the Surface is reused across resizes).

### P8 · Resizable PiP  `[needs device]`
- One `detectTransformGestures` handles single-finger **drag** (reposition) and **pinch** (resize) so
  they never fight; **double-tap** restores default size + position.
- Aspect locked (9:16 front / 16:9 single); `PipMath` bounds scale to 0.6×–2.2× and caps width at 70%
  of the stage; `miniGeo` clamps the mini on-screen. Size + offset live in the ViewModel
  (`pipScale`, `pipOffsetX/Y`) so they **persist across mode + orientation changes**.
- Works in Single-Lens + Front/Back. The mini never covers the zoom bar / Record (stage-clamped).

### P9 · Independent Front/Back aspects  `[needs device]`
- `FrontBackAspect` {BOTH_PORTRAIT, FRONT_WIDE, BACK_WIDE}: Back 9:16 · Front 16:9 and the reverse,
  in **PiP and Split, both orientations**. A cycle pill in the Front/Back controls shows the assignment.
- Each camera's GL feed is cropped to its panel's aspect (cover, never stretch) — one camera's aspect
  never distorts the other; circles stay circular; front mirroring/orientation preserved.
- **Preview-only:** the recorded files keep their configured format (dual 9:16 by default). Changing
  the preview layout never silently changes recording resolution or orientation.

### P10 · Genuine 1080p60  `[needs device]`
- `CapabilityProbe` now probes **every** output size's `getOutputMinFrameDuration` (was `take(12)`)
  and `streamFpsCaps` checks fps across **all** qualifying sizes (was largest-only). A 1920×1080@60
  buffer is no longer masked by a 30 fps 4:3 buffer.
- `CONTROL_AE_TARGET_FPS_RANGE` is locked via `bestFpsRange(fps)` (already present); `chooseStreamSize`
  picks a 60 fps-capable stream; `FormatSelection` downgrades to 30 with a plain reason when no stream
  delivers 60. **Never advertise a rate the capture session can't deliver; no duplicated 30 fps as 60.**
- Device verification: record 1080p60, confirm the MP4 reports true 60 fps (ffprobe), sustained rate,
  no dropped-frame duplication, audio synced; confirm 4K60/dual-4K60 are only offered when supported.

---

## Phase C — verification

- **Local compile:** `domain/camera/gl/record` compiles clean (Kotlin harness, exit 0).
- **Unit tests:** **149 passed, 0 failed** (was 120). New: `GuideMapTest` (11), `StartSyncTest` (6),
  `LevelMathTest` (7), `PipMathTest` (4), `FrontBackAspectTest` (5); removed the rejected
  `ZoomTrackerRectTest` (4). Net +29.
- **CI:** authoritative for `ui/` + `data/` and the APK — see the run on the final commit (below).
- **Regression (P11):** the recording audio pipeline (`AudioCapture`) is unchanged; the muxer origin
  shift preserves A/V sync; manual controls, mirror preview, zoom, PiP/Split switching, orientation
  and finalization paths are untouched except the scoped fixes above. All 149 domain tests pass,
  including the prior audio-clock, crop, EIS, format and zoom suites. **[needs device]** for the
  on-device regression checklist in `docs/TESTING.md`.

## Phase D — limitations (honest)

- **No device/emulator here.** AF feel, close-focus limits, 4K startup timings, guide-map tracking,
  level accuracy vs a reference, TextureView clipping/latency, PiP gestures, independent aspects,
  1080p60 metadata — all **[needs device]**. The P3 before/after table is a **schematic**, not measured.
- TextureView mini may add preview latency; verify no black frames on layout toggle.
- Level remap sign should be confirmed on device; `rotationOffset` calibration is available.
- HEVC is still gated on 4K HEVC support (conservative); a 1080p-only-HEVC device uses AVC. This is a
  deliberate safety choice, not a 60 fps defect.
- Front single-lens tap-to-focus keeps continuous AF (front AF regions are not wired to the front
  session); the ring still shows. Baked-rotation HAL AF-region mapping follows the existing convention.
- Horizon lock ±~11.3°; Front/Back HD ≤30; ~10% edge-guard overscan; MP4 crash-unfinalizable — unchanged.

## Modified / new files

- **review:** `ReviewViewModel.kt`, `ReviewScreen.kt` (P2, P4)
- **record:** `DualRecorder.kt`, `Muxer.kt`, `VideoEncoder.kt`, **new** `domain/StartSync.kt` (P3)
- **camera:** `CameraEngine.kt`, `CapabilityProbe.kt`, `GyroStabilizer.kt` (P1, P6, P10)
- **gl:** `RenderThread.kt`, `RenderParams.kt` (P3, P5)
- **domain (new):** `GuideMap.kt`, `LevelMath.kt`, `PipMath.kt`, `FrontBackAspect.kt`; `ZoomModel.kt` (P5)
- **ui:** `CameraScreen.kt`, `CameraViewModel.kt`, `CameraUiState.kt`, `components/Overlays.kt`,
  `components/BottomControls.kt` (P1, P3, P5–P10)
- **tests (new):** `GuideMapTest`, `StartSyncTest`, `LevelMathTest`, `PipMathTest`, `FrontBackAspectTest`;
  removed `ZoomTrackerRectTest`.

## Commits & PR

- `5cb5de8` — playback lifecycle + single audible stream (P2, P4)
- `9652eb7` — 4K start origin anchor + instrumentation (P3 record side)
- `19ec546` — guide map, AF, level, clipping, PiP, aspects, 60fps (P1, P3 GL, P5–P10)
- `bc48168` — AUDIT-15, TESTING, napkin, RESEARCH/ARCHITECTURE, README

**CI:** run **46885171253** on `bc48168` → **SUCCESS** (`build => success`). The build job runs
`./gradlew :app:assembleDebug :app:testDebugUnitTest` with `set -o pipefail`, so success means the APK
compiled (including every `ui/` change) **and all unit tests passed on CI**. Artifacts:
`TwinTake-debug-apk` **14,490,519 B**, `unit-test-reports` **26,843 B**. Local harness: **149/149**.

**PR #2 remains OPEN. Nothing merged, released, or branch-deleted.** (A subsequent docs-only commit
may carry this filled-in CI result; the code under test is `19ec546`.)
