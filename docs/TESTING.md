# TwinTake — Testing & Verification

## Automated (run on every push via `.github/workflows/build.yml`)
- `:app:assembleDebug` — full Compose + Camera2 + GL + MediaCodec compile, APK artifact.
- `:app:testDebugUnitTest` — 81 domain tests (crop geometry, zoom split, format fallbacks,
  bitrates/storage, white balance, EIS clamp, manual mapping, filenames, trim, time formatting).

## Local sandbox verification (this environment)
- Domain logic compiled + executed with a JDK (PyPI `jdk4py`) + Kotlin compiler (embedded in the
  Kotlin Jupyter wheel) against a JUnit-compatible harness: **81/81 pass**.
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

### Orientation / framing
- [ ] Preview AND both saved files are upright when held in portrait — no tilting the phone.
      Rotation uses SENSOR_ORIENTATION + LENS_FACING + Display.getRotation(); front is mirrored.
      The GL transform also detects/removes any rotation the SurfaceTexture matrix already applies
      (pre-rotating HALs), so standard AND pre-rotated devices come out upright.
- [ ] Front/Back: back and front each get independent rotation/mirror; both upright.
- [ ] Rotate phone to landscape mid-preview → crop roles swap, files stay upright.
- [ ] Front camera mirror toggle behaves as expected in preview and file.
- [ ] If a phone is still sideways: Settings → Preview & video rotation (Auto/+90/+180/+270)
      calibrates it; applies to preview AND both recordings.
- [ ] Tap the viewfinder to focus there (tap maps through the sensor framing + output rotation).

### Viewfinder layout
- [ ] Single Lens: ONE full-screen viewfinder (whole upright sensor) with translucent 9:16 + 16:9
      crop boxes; guides toggle in Settings → Viewfinder overlays → Framing guides.
- [ ] Front/Back: side-by-side Back | Front panels (split view is only here + in review).

### Zoom
- [ ] Dial + pinch + presets smoothly reach 100x via CONTROL_ZOOM_RATIO (SCALER_CROP_REGION on <API30).
- [ ] Zoom mini viewfinder appears at >=15x: the 1x wide feed with a live amber tracking box for the
      zoomed region (GL-drawn, preview only — never recorded).
- [ ] Ultrawide 0.5x available only on devices reporting zoomMin<1.
- [ ] Zoom-lock toggle reduces shake at 50x+ (larger crop margin).

### Stabilization
- [ ] Stabilisation on vs off visibly steadier; horizon line stays level within ±15°.
- [ ] Active at 4K60 on supported devices: PREVIEW_STABILIZATION (API33+) or ON set as a session
      parameter, plus gyro EIS crop with headroom (no black edges). Where the HAL can't stabilize
      4K60 it reports OFF and the gyro EIS keeps footage steady.
- [ ] Level indicator turns green at ≤1° roll.

### Manual controls
- [ ] Compact tab bar (EV | Temp | Tint | ISO | Shutter | Blur) + ONE active dial + Reset all;
      most of the live viewfinder stays visible while adjusting.
- [ ] Each dial visibly changes the image in real time (AE comp / WB gains / ISO / shutter via the
      Camera2 repeating request; blur via the shader). Reset all restores auto.
- [ ] Temp/Tint disabled with a note without MANUAL_POST_PROCESSING; ISO/Shutter without MANUAL_SENSOR.
- [ ] Tap to focus; long-press locks AE/AF (banner shows), long-press releases.

### Concurrent Front/Back
- [ ] On a supporting device: two upright 9:16 files (Back `_P` + Front `_L`), HD/30 forced,
      shown side by side in the viewfinder and in review (labels Back / Front). Both record even
      if the landscape output was switched off in Single Lens mode.
- [ ] On a non-supporting device: mode disabled with a plain reason; Single Lens still works.

### HUD / thermal / storage
- [ ] RES/FPS pill + format drawer; unsupported options disabled with reasons.
- [ ] Storage estimate updates with format changes; matches free space ballpark.
- [ ] Audio meter pulses red on clipping (shout test).
- [ ] Thermal: NO banner on cold launch or at NONE/LIGHT/MODERATE. Banner only at SEVERE; quality
      downgrades at CRITICAL; EMERGENCY while recording → safe-stop with finalized files.

### Review / trim / export
- [ ] Auto-review opens side-by-side; synced scrubber; play/pause both.
- [ ] Trim range → "Trim & save" writes lossless trimmed files to Gallery; originals preserved.
- [ ] Save-to-Gallery off → files in app dir; "Save originals" exports them.

### Settings persistence
- [ ] All toggles/selectors persist across app restarts; theme applies to Settings only.
- [ ] Keep-manual-controls restores dials next session; off resets them.

## Known limits to confirm are graceful (not crashes)
- MP4 after process crash → orphaned pending items cleaned on next launch (no corrupt gallery file).
- 4K60 dual-encode on weak SoCs → disabled combo with reason, never a hard failure.
