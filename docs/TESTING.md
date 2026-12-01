# TwinTake — Testing & Verification

## Automated (run on every push via `.github/workflows/build.yml`)
- `:app:assembleDebug` — full Compose + Camera2 + GL + MediaCodec compile, APK artifact.
- `:app:testDebugUnitTest` — 76 domain tests (crop geometry, zoom split, format fallbacks,
  bitrates/storage, white balance, EIS clamp, manual mapping, filenames, trim, time formatting).

## Local sandbox verification (this environment)
- Domain logic compiled + executed with a JDK (PyPI `jdk4py`) + Kotlin compiler (embedded in the
  Kotlin Jupyter wheel) against a JUnit-compatible harness: **76/76 pass**.
- Framework code (`camera/`, `gl/`, `record/`, `data/TakeRepository`) compile-checked against AOSP
  `android.jar` (API 35). Caught + fixed a real API-name bug (`LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`).
- Compose UI cannot compile locally (androidx artifacts unreachable); CI is authoritative for it.

## On-device smoke checklist (requires a physical phone; camera/GL can't run in CI)
Run on a recent flagship (concurrent + 4K60 capable) AND a mid-range phone (fallback paths).

### Core dual recording
- [ ] Single Lens: record 10s → two files appear in `Movies/TwinTake/<project>/`, `_P` is 1080×1920,
      `_L` is 1920×1080; portrait keeps full height, landscape full width (compare framing).
- [ ] Landscape Off → only `_P` file produced.
- [ ] Independent tiers: Portrait 4K + Landscape HD → 2160×3840 + 1920×1080.
- [ ] 24 / 30 / 60 fps reflected in file metadata (ffprobe) and smooth playback.
- [ ] Audio present and in sync in BOTH files; clap test shows aligned spike.
- [ ] Pause/resume → no timestamp jump; total duration excludes paused time.
- [ ] Timelapse 30x → short file, no audio, motion sped up.

### Orientation / framing (verify rotation sign on device)
- [ ] Files are upright when phone held portrait. If a class of devices shows rotated/mirrored
      output, flip the rotation sign in `gl/TexTransform.kt` (documented convention) and re-test.
- [ ] Rotate phone to landscape mid-preview → crop roles swap, files stay upright.
- [ ] Front camera mirror toggle behaves as expected in preview and file.

### Zoom
- [ ] Dial + pinch + presets reach 100x; PiP tracker appears >15x with a live framing rect.
- [ ] Ultrawide 0.5x available only on devices reporting zoomMin<1.
- [ ] Zoom-lock toggle reduces shake at 50x+ (larger crop margin).

### Stabilization
- [ ] Stabilisation on vs off visibly steadier; horizon line stays level within ±15°.
- [ ] Level indicator turns green at ≤1° roll.

### Manual controls
- [ ] EV/Temp/Tint/ISO/Shutter dials change the image; Reset all restores auto.
- [ ] Temp/Tint disabled with a note on cameras without MANUAL_POST_PROCESSING.
- [ ] Tap to focus; long-press locks AE/AF (banner shows), long-press releases.

### Concurrent Front/Back
- [ ] On a supporting device: mode enabled, front PiP composited into both files, HD/30 forced.
- [ ] On a non-supporting device: mode disabled with a plain reason; Single Lens still works.

### HUD / thermal / storage
- [ ] RES/FPS pill + format drawer; unsupported options disabled with reasons.
- [ ] Storage estimate updates with format changes; matches free space ballpark.
- [ ] Audio meter pulses red on clipping (shout test).
- [ ] Thermal: warm the device (4K60 long take) → banner; severe → next take downgrades; emergency
      while recording → safe-stop with finalized files.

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
