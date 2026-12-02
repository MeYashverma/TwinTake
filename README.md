<div align="center">

<img src="website/assets/logo.svg" width="84" alt="TwinTake logo">

# TwinTake

**One take. Two files.** A professional, open-source Android camera that records
**Portrait (9:16)** and **Landscape (16:9)** video *simultaneously* — each from the whole sensor,
not a crop of the other. Pro stabilization, 0.5–100× zoom, and real manual controls.

[![Build & Test](https://github.com/MeYashverma/TwinTake/actions/workflows/build.yml/badge.svg)](https://github.com/MeYashverma/TwinTake/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/MeYashverma/TwinTake?color=E5484D&label=release)](https://github.com/MeYashverma/TwinTake/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-F5B84C.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-10%2B-7BD88F.svg)
![Tests](https://img.shields.io/badge/tests-296%20passing-7BD88F.svg)

**[Website](https://meyashverma.github.io/TwinTake/)** · **[Download APK](https://github.com/MeYashverma/TwinTake/releases/latest)** · **[Architecture](docs/ARCHITECTURE.md)** · **[Testing](docs/TESTING.md)**

Kotlin · Jetpack Compose (Material 3, dark-first) · Camera2 · OpenGL ES · MediaCodec / MediaMuxer

</div>

---

## Screens

<p align="center">
  <img src="website/assets/screens/main.jpg" width="23%" alt="Dual-framing camera screen">
  <img src="website/assets/screens/zoom.jpg" width="23%" alt="100x zoom with guide map">
  <img src="website/assets/screens/styles.jpg" width="23%" alt="Photographic Styles tuner">
  <img src="website/assets/screens/review.jpg" width="23%" alt="Review and trim">
</p>

<sub>Screens are faithful renderings of the app's Compose layout with a sample scene. Camera/GL behavior is device-dependent — see the [on-device checklist](docs/TESTING.md).</sub>

## Why it's different

Most "dual" modes record one video and crop a second from it, throwing away resolution. TwinTake keeps
the **full 4:3 sensor frame** and derives each output independently:

- **9:16** keeps the full sensor **height** and trims the sides — true vertical framing.
- **16:9** keeps the full sensor **width** and trims top/bottom — true wide framing.
- Each is encoded to its **own file** at HD or 4K, 24/30/60 fps, H.264 or H.265. Neither is a crop of the other.

## Highlights

- **Dual-format engine** — independent 9:16 + 16:9 crops from the full sensor, each its own H.265/H.264 file.
- **Independent settings** — Portrait HD/4K, Landscape HD/4K/Off, 24/30/60 fps.
- **0.5–100× zoom** — curved haptic dial + pinch + presets, hardware lens switching + digital crop,
  wide-angle guide map past 15×, zoom-lock stabilization at 50×+.
- **Stabilization** — hardware OIS / video-EIS first, then opt-in gyro-assisted software EIS + horizon lock.
  True 1:1 proportions hold under warp — no black corners.
- **Pro manual controls** — EV, white-balance Temp & Tint, ISO, Shutter, cinematic Blur on responsive dials.
- **First-class focus** — continuous AF + tap-to-focus with a focus ring, long-press AE/AF lock, and manual
  focus (`LENS_FOCUS_DISTANCE`) where supported. AF↔MF never restarts the preview.
- **Photographic Styles** — a compact iOS-style tuner (warmth/tone pad + undertone + 8 presets), graded live
  in GL on the preview *and* the recording.
- **Front/Back** — concurrent dual-camera capture (where the phone supports it), composited as PiP.
- **Review** — side-by-side playback, synced scrubber, lossless trim, one-tap export.
- **Pause/resume** — the most-requested pro feature, implemented.
- **Pro HUD** — compact RES/FPS badges, project folders, storage-time estimate, audio meter, thermal banner
  with automatic quality fallback, grid/crosshair/level overlays (never recorded).
- **Graceful fallbacks** — every unsupported combo is disabled with a plain-language reason.

## Download

Grab the signed stable APK from the **[latest release](https://github.com/MeYashverma/TwinTake/releases/latest)**
and sideload it (allow "install unknown apps" for your browser). It's signed with the project's reproducible
release key, so you can upgrade in place. Requires **Android 10+ (API 29)**.

## Build

Requires Android SDK 35 + JDK 17 (standard Android toolchain):

```bash
./gradlew :app:assembleDebug        # APK at app/build/outputs/apk/debug/
./gradlew :app:assembleRelease      # signed, non-debuggable release APK
./gradlew :app:testDebugUnitTest    # 296 unit tests
```

CI ([`.github/workflows/build.yml`](.github/workflows/build.yml)) builds the APK and runs tests on every push.
Pushing a `v*` tag runs [`release.yml`](.github/workflows/release.yml) to publish a signed release APK.
minSdk 29 (Android 10), targetSdk 35.

## Website

The marketing site lives in [`website/`](website/) — a dependency-free static page (HTML/CSS/JS) that mirrors
the app's design tokens. It deploys to **GitHub Pages** via [`.github/workflows/pages.yml`](.github/workflows/pages.yml)
on pushes to `main`. Preview locally:

```bash
cd website && python3 -m http.server 8080   # then open http://localhost:8080
```

## Project layout

| Path | What |
|------|------|
| `app/src/main/java/com/twintake/camera/domain` | Pure, unit-tested logic (crop geometry, zoom, formats, styles, EIS math) |
| `.../camera` | Camera2 controller + capability probing |
| `.../gl` | OpenGL ES renderer (EGL, shaders, warp, cover-clip) |
| `.../record` | MediaCodec encoders + MediaMuxer + audio capture |
| `.../ui` | Jetpack Compose screens & components |
| `website/` | GitHub Pages marketing site |
| `docs/` | Research, architecture, testing, per-iteration audits |

## Docs

- [`docs/RESEARCH.md`](docs/RESEARCH.md) — competitor + API research and decisions.
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — pipeline, module map, fallbacks, limitations.
- [`docs/TESTING.md`](docs/TESTING.md) — automated + on-device verification checklist.
- [`docs/AUDIT-20.md`](docs/AUDIT-20.md) — video iteration audit.
- [`docs/AUDIT-ORIENTATION-01.md`](docs/AUDIT-ORIENTATION-01.md) — Iteration 24 orientation/geometry/adaptive-UI audit.

## Status & honest limitations

Complete implementation; domain logic is unit-tested (296 tests) and framework code is compile-verified on CI.
Camera/GL behavior requires on-device confirmation — CI cannot exercise a real camera. Known limitations
(radial blur ≠ depth blur, sharpen ≠ true super-resolution, no MP4 crash-finalize) are documented in
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

**Photo Mode (Iterations 22–23, in progress on PR #3):** a PHOTO mode alongside video — one shutter
yields a Portrait 9:16 **and** a Landscape 16:9 crop of the *same* full-resolution sensor frame.
Iteration 23 adds **genuine RAW/DNG, HEIC (native or real software HEIF), and Ultra HDR** capture
(each probed independently, never faked), a **dynamic zoom guide map**, **smooth zoom** (interpolated
render + coalesced hardware crop), **separate Photo/Video camera state**, and a **reversible PIP toggle**.
Core is CI-verified (build + 267 tests); on-device capture on the OPPO K13 Turbo Pro is pending
**[needs device]**. Burst / Bracketing / Night remain honestly gated. See
[`docs/PHOTO-MODE.md`](docs/PHOTO-MODE.md), [`docs/PHOTO-ARCHITECTURE.md`](docs/PHOTO-ARCHITECTURE.md),
[`docs/AUDIT-PHOTO-02.md`](docs/AUDIT-PHOTO-02.md), and [`docs/ITER23-RESEARCH.md`](docs/ITER23-RESEARCH.md).

**Orientation, geometry & adaptive UI (Iteration 24, in progress on PR #3):** fixes the "slight tilt →
excessive rotation + squeeze" bug at its mathematical root — the horizon roll now uses the gravity
projection (not the gimbal-degenerate Euler angle) and is applied as a **screen-space isotropic rotation**,
so a square stays a square at any tilt (proven anisotropy 1.00000 vs the old 1.16 at 15°). A single
gravity-referenced device rotation removes a latent double-rotation, and upright buckets gained hysteresis.
The UI is now **adaptive**: portrait keeps its hierarchy; landscape is a designed left-context /
maximized-preview / right-control rail layout (both directions, foldable/tablet-safe), with manual controls
as a side panel and PIP/guide that reposition on rotation without resetting. Rotation never reopens the
camera. CI-verified (build + 296 tests); on-device calibration on the OPPO K13 Turbo Pro is pending
**[needs device]**. See [`docs/AUDIT-ORIENTATION-01.md`](docs/AUDIT-ORIENTATION-01.md) and
[`docs/ITER24-RESEARCH.md`](docs/ITER24-RESEARCH.md).

## License

[MIT](LICENSE) © 2026 MeYashverma. Built in the open.
