# TwinTake

**One take, two files.** A professional Android camera that records **Portrait (9:16)** and
**Landscape (16:9)** video *simultaneously* from a single take — plus pro-grade stabilization,
0.5x–100x zoom, and full manual controls. Inspired by ContentCam; built open and complete.

Kotlin · Jetpack Compose (Material 3, dark-first) · Camera2 · OpenGL ES · MediaCodec/MediaMuxer.

## Highlights
- **Dual-format engine** — full 4:3 sensor → independent 9:16 (full height) and 16:9 (full width)
  crops, each encoded to its own H.265/H.264 file. Neither is a crop of the other.
- **Independent settings** — Portrait HD/4K, Landscape HD/4K/Off, 24/30/60 fps.
- **100x zoom** — rotary dial + pinch + presets, hardware lens switching + digital crop, PiP
  wide-angle tracker past 15x, zoom-lock stabilization at 50x+.
- **Stabilization** — hardware OIS/video-EIS + gyro-assisted software EIS + horizon lock.
- **Pro manual controls** — EV, Temp, Tint, ISO, Shutter, cinematic Blur; responsive pro dials.
- **First-class focus** — continuous AF + tap-to-focus with a focus ring + long-press AE/AF lock, and
  manual focus (near→∞) via `LENS_FOCUS_DISTANCE` on lenses that support it. AF↔MF never restarts preview.
- **Pro HUD** — live RES/FPS pill, project folders, storage-time estimate, audio clip meter,
  thermal banner with automatic quality fallback, grid/crosshair/level overlays (never recorded).
- **Front/Back** — concurrent dual-camera capture (where the phone supports it) composited as PiP.
- **Review** — side-by-side playback, synced scrubber, lossless trim, one-tap export.
- **Pause/resume** — the top ContentCam user request, implemented.
- **Graceful fallbacks** — every unsupported combo is disabled with a plain-language reason.

## Build
Requires Android SDK 35 + JDK 17 (standard Android toolchain):
```bash
./gradlew :app:assembleDebug        # APK at app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest    # 169 domain unit tests
```
CI (`.github/workflows/build.yml`) builds the APK and runs tests on every push, uploading both as
artifacts. minSdk 29 (Android 10), targetSdk 35.

## Docs
- [`docs/RESEARCH.md`](docs/RESEARCH.md) — competitor + API research, skills inspected, decisions.
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — pipeline, module map, fallbacks, limitations.
- [`docs/TESTING.md`](docs/TESTING.md) — automated + on-device verification checklist.
- [`.claude/napkin.md`](.claude/napkin.md) — curated project runbook (persistent memory).

## Status
Complete implementation; domain logic unit-tested and framework code compile-verified. Camera/GL
behavior requires on-device confirmation (see the smoke checklist) — CI cannot exercise a real
camera. Honest limitations (radial blur ≠ depth blur, sharpen ≠ true super-resolution, no MP4
crash-finalize) are documented in `docs/ARCHITECTURE.md`.
