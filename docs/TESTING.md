# TwinTake — Testing & Verification

## Automated (run on every push via `.github/workflows/build.yml`)
- `:app:assembleDebug` — full Compose + Camera2 + GL + MediaCodec compile, APK artifact.
- `:app:testDebugUnitTest` — 149 domain tests (crop geometry + center-crop aspect + exact UV cover-fit,
  zoom split, format fallbacks, bitrates/storage, white balance, EIS clamp + rate-independent damping,
  manual mapping, filenames, trim, time formatting, orientation + effective aspect rotation,
  guide-map real-crop + tap mapping, start-sync origin anchor, gravity level, PiP bounds, Front/Back aspects).

## Local sandbox verification (this environment)
- Domain logic compiled + executed with a JDK (PyPI `jdk4py`) + Kotlin compiler (embedded in the
  Kotlin Jupyter wheel) against a JUnit-compatible harness: **149/149 pass**.
- Framework code (`camera/`, `gl/`, `record/`, `data/TakeRepository`) compile-checked against AOSP
  `android.jar` (API 35). Caught + fixed a real API-name bug (`LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`).
- Compose UI cannot compile locally (androidx artifacts unreachable); CI is authoritative for it.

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

## Known limits to confirm are graceful (not crashes)
- MP4 after process crash → orphaned pending items cleaned on next launch (no corrupt gallery file).
- 4K60 dual-encode on weak SoCs → disabled combo with reason, never a hard failure.
