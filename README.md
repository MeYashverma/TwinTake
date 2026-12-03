<div align="center">

<img src="website/assets/banner.jpg" width="100%" alt="TwinTake — One take. Two files. Simultaneous 9:16 + 16:9 capture, every frame upright.">

# TwinTake

**One take. Two files.** A professional, open-source Android camera that records
**Portrait (9:16)** and **Landscape (16:9)** video *simultaneously* — each from the whole sensor,
not a crop of the other. Photo mode, Horizon Lock, multi-frame zoom enhancement, and real manual controls.

[![Build & Test](https://github.com/MeYashverma/TwinTake/actions/workflows/build.yml/badge.svg)](https://github.com/MeYashverma/TwinTake/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/MeYashverma/TwinTake?color=E5484D&label=release)](https://github.com/MeYashverma/TwinTake/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-F5B84C.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-10%2B-7BD88F.svg)
![Tests](https://img.shields.io/badge/tests-346%20passing-7BD88F.svg)

**[Website](https://meyashverma.github.io/TwinTake/)** · **[Download APK](https://github.com/MeYashverma/TwinTake/releases/latest)** · **[Architecture](docs/ARCHITECTURE.md)** · **[Testing](docs/TESTING.md)**

Kotlin · Jetpack Compose (Material 3, dark-first) · Camera2 · OpenGL ES 3.0 · MediaCodec / MediaMuxer

</div>

---

## What’s new in v1.3.0

Three engineered camera upgrades, built on the existing architecture (no rewrite), shipped in the signed
**v1.3.0** APK. The pure logic is unit-tested locally and on CI (**346 tests**); the framework/Compose
integration compiles on CI. Camera/GL behavior is device-dependent, so each item is labeled honestly below and
in [`docs/AUDIT-25.md`](docs/AUDIT-25.md) — we distinguish what is **implemented + tested** from what still
**needs on-device confirmation** rather than overclaim.

> **Revision after on-device feedback:** the auto-rotation was **removed** — the camera is now **locked to
> portrait** (no spinning icons, no landscape reflow). And the zoom enhancement was **overhauled**: the burst
> now captures the **full sensor** (the HAL-zoomed JPEG was already soft, so super-resolution had no real detail
> to recover) and a stronger, honest detail stage makes the recovered detail visible.

- **Full Horizon Lock** *(geometry tested; pipeline needs device)* — a dedicated **Off / Standard / Horizon Lock**
  stabilization selector. Horizon Lock keeps the horizon level through a **full 360°** device rotation using
  gyro + gravity, with an exact dynamic inscribed-rectangle crop (no black corners, no stretch). The crop cost
  is documented (4:3→16:9 worst ≈1.53× at ~60°). A persistent on-screen badge shows the active mode, including
  while recording. See [`docs/HORIZON-LOCK.md`](docs/HORIZON-LOCK.md).
- **Portrait-locked UI** *(auto-rotation removed by request)* — turning the phone no longer rotates the controls
  or re-flows the layout; the camera stays portrait. Preview, photos and recordings remain upright, and the
  per-device rotation offset still corrects HAL-specific sideways images. See [`docs/ORIENTATION-UX.md`](docs/ORIENTATION-UX.md).
- **Multi-frame zoom enhancement** *(core tested; quality needs device)* — an honest **Off / Auto / Enhanced**
  control. At high zoom it captures a **full-sensor** burst and reconstructs **real** subpixel detail (classical
  multi-frame super-resolution, the Pixel Super Res Zoom approach) with anti-ghosting, then a multi-scale
  sharpen + clarity stage makes that detail visible — **not** neural hallucination, no model download, no cloud.
  The full-resolution original is always preserved with EXIF; processing is cancellable and falls back gracefully.
  In **Auto**, enhancement engages only when the cropped region still fits the working resolution (roughly
  ≥3× on a 4096-px sensor); below that it is a no-op by design. See [`docs/AI-IMAGING.md`](docs/AI-IMAGING.md).

### Earlier — v1.2.0

- **Photo mode** — one shutter yields a Portrait 9:16 **and** a Landscape 16:9 still from the *same*
  full-resolution sensor frame. JPEG, HEIC (native or real software HEIF), Ultra HDR, and genuine RAW/DNG —
  each probed independently, never faked.
- **Upright preview, fixed** — devices that bake sensor rotation into the SurfaceTexture transform stay
  upright with the offset left on **Auto**. The invariant
  `baked sensor rotation + shader rotation == desired upright` is unit-tested for rear (90°) and front (270°)
  sensors across all four uprights.
- **Isotropic horizon roll** — the horizon lock uses the gravity projection (not a gimbal-degenerate Euler
  angle) applied as a screen-space isotropic rotation, so a square stays a square at any tilt
  (proven anisotropy 1.00000 vs the old 1.16 at 15°).

Research, the OEM comparison matrix (Samsung / vivo / Pixel / Xiaomi / OPPO), and the audit are in
[`docs/ITER25-RESEARCH.md`](docs/ITER25-RESEARCH.md) and [`docs/AUDIT-25.md`](docs/AUDIT-25.md).

## Screens

<p align="center">
  <img src="website/assets/screens/main.jpg" width="23%" alt="Viewfinder: 9:16 main with a 16:9 PiP mini and the Horizon Lock badge">
  <img src="website/assets/screens/photo.jpg" width="23%" alt="Photo mode: white shutter, quick settings, dual-aspect chips">
  <img src="website/assets/screens/enhance.jpg" width="23%" alt="Zoom enhancement: Off / Auto / Enhanced selector at 5x">
  <img src="website/assets/screens/manual.jpg" width="23%" alt="Manual controls: ISO dial ruler">
</p>

<p align="center">
  <img src="website/assets/screens/styles.jpg" width="23%" alt="Photographic Styles: tone pad and presets">
  <img src="website/assets/screens/recording.jpg" width="23%" alt="Recording: timer, audio meter, stop">
  <img src="website/assets/screens/zoom.jpg" width="23%" alt="Zoom: arc ruler with presets">
  <img src="website/assets/screens/review.jpg" width="23%" alt="Review and trim: both takes side by side">
</p>

<sub>Screens are faithful renderings of the app's Compose UI (layouts transcribed from the shipped
components) over sample scenes — reproducible via [`tools/screens/`](tools/screens/). Camera/GL behavior
is device-dependent; see the [on-device checklist](docs/TESTING.md).</sub>

## Why it's different

Most "dual" modes record one video and crop a second from it, throwing away resolution. TwinTake keeps
the **full 4:3 sensor frame** and derives each output independently:

- **9:16** keeps the full sensor **height** and trims the sides — true vertical framing.
- **16:9** keeps the full sensor **width** and trims top/bottom — true wide framing.
- Each is encoded to its **own file** at HD or 4K, 24/30/60 fps, H.264 or H.265. Neither is a crop of the other.
- The preview **is** the encoded crop (WYSIWYG) — what you frame is exactly what the file contains.

## Highlights

- **Dual-format engine** — independent 9:16 + 16:9 crops from the full sensor, each its own H.265/H.264 file.
- **Photo mode** — dual-aspect stills, JPEG / HEIC / Ultra HDR / RAW-DNG, optional gallery save + originals.
- **Portrait-locked UI** — a stable portrait hierarchy (auto-rotation removed by request); PiP ↔ Split toggle;
  surfaces persist so layout changes are instant with zero black frames.
- **Independent settings** — Portrait HD/4K, Landscape HD/4K/Off, 24/30/60 fps.
- **0.5–100× zoom** — curved haptic dial + pinch + presets, hardware lens switching + digital crop,
  wide-angle guide map past 15×, zoom-lock stabilization at 50×+.
- **Stabilization** — hardware OIS / video-EIS first, then opt-in gyro-assisted software EIS. A dedicated
  **Off / Standard / Horizon Lock** selector adds full-360° horizon leveling with a dynamic crop (v1.3.0).
  True 1:1 proportions hold under warp — no black corners.
- **Zoom enhancement** *(v1.3.0)* — honest Off / Auto / Enhanced multi-frame
  super-resolution at high zoom: real recovered detail + denoise, original always kept, no hallucinated texture.
- **Pro manual controls** — EV, white-balance Temp & Tint, ISO, Shutter, cinematic Blur on responsive dials.
- **First-class focus** — continuous AF + tap-to-focus with a focus ring, long-press AE/AF lock, and manual
  focus (`LENS_FOCUS_DISTANCE`) where supported. AF↔MF never restarts the preview.
- **Photographic Styles** — a compact iOS-style tuner (warmth/tone pad + undertone + 8 presets), graded live
  in GL on the preview, the recording *and* photos.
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
./gradlew :app:testDebugUnitTest    # 346 unit tests
```

CI ([`.github/workflows/build.yml`](.github/workflows/build.yml)) builds the APK and runs tests on every push.
Pushing a `v*` tag runs [`release.yml`](.github/workflows/release.yml) to publish a signed release APK.
minSdk 29 (Android 10), targetSdk 35.

## Website & screenshots

The marketing site lives in [`website/`](website/) — a dependency-free static page (HTML/CSS/JS) that mirrors
the app's design tokens, with an inline premium icon set and responsive layouts. It deploys to **GitHub Pages**
via [`.github/workflows/pages.yml`](.github/workflows/pages.yml) on pushes to `main`. Preview locally:

```bash
cd website && python3 -m http.server 8080   # then open http://localhost:8080
```

The screenshots are produced by [`tools/screens/`](tools/screens/): the app's actual Compose HUD is
transcribed to SVG over sample viewfinder scenes and rasterized with `resvg` + Inter. To regenerate:

```bash
cd tools/screens && npm install && npm run render   # needs ImageMagick for the scene crops
```

## Project layout

| Path | What |
|------|------|
| `app/src/main/java/com/twintake/camera/domain` | Pure, unit-tested logic (crop geometry, orientation, zoom, formats, styles, photo, EIS math) |
| `.../camera` | Camera2 controller + capability probing |
| `.../gl` | OpenGL ES renderer (EGL, shaders, warp, cover-clip, rotation) |
| `.../record` | MediaCodec encoders + MediaMuxer + audio capture |
| `.../photo` | Photo capture pipeline (EXIF normalize, upright crop, HEIF/DNG encode) |
| `.../ui` | Jetpack Compose screens & components (portrait-locked HUD) |
| `website/` | GitHub Pages marketing site |
| `tools/screens/` | Faithful screenshot renderer (Compose HUD → SVG → PNG) |
| `docs/` | Research, architecture, testing, per-iteration audits |

## Docs

- [`docs/RESEARCH.md`](docs/RESEARCH.md) — competitor + API research and decisions.
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — pipeline, module map, fallbacks, limitations.
- [`docs/TESTING.md`](docs/TESTING.md) — automated + on-device verification checklist.
- [`docs/PHOTO-MODE.md`](docs/PHOTO-MODE.md) · [`docs/PHOTO-ARCHITECTURE.md`](docs/PHOTO-ARCHITECTURE.md) — photo pipeline.
- [`docs/HORIZON-LOCK.md`](docs/HORIZON-LOCK.md) — full-360° horizon leveling, dynamic crop geometry and cost.
- [`docs/AI-IMAGING.md`](docs/AI-IMAGING.md) — honest multi-frame zoom enhancement (classical SR, no hallucination).
- [`docs/ORIENTATION-UX.md`](docs/ORIENTATION-UX.md) — portrait-locked UI and the upright-preview invariant.
- [`docs/AUDIT-25.md`](docs/AUDIT-25.md) · [`docs/ITER25-RESEARCH.md`](docs/ITER25-RESEARCH.md) — Iteration 25 audit + OEM research.
- [`docs/AUDIT-20.md`](docs/AUDIT-20.md) — video iteration audit.
- [`docs/AUDIT-ORIENTATION-01.md`](docs/AUDIT-ORIENTATION-01.md) — Iteration 24 orientation/geometry/adaptive-UI audit
  (incl. §2.8, the baked-sensor-transform rotation fix).

## Status & honest limitations

Complete implementation; domain logic is unit-tested (**346 tests**) and framework code is compile-verified on
CI. Camera/GL behavior requires on-device confirmation — CI cannot exercise a real camera. Known limitations
(radial blur ≠ depth blur, classical multi-frame SR ≠ neural detail, no MP4 crash-finalize) are documented in
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

**Shipped in v1.3.0 (Iteration 25):** Full Horizon Lock (Off / Standard / Horizon Lock, full-360° gravity-referenced
leveling with an exact dynamic crop), a portrait-locked UI (auto-rotation removed by request), and honest
multi-frame zoom enhancement (full-sensor burst → classical subpixel super-resolution → multi-scale sharpen +
clarity, original always kept). The core is CI-verified (build + **346 tests**); on-device capture quality and
calibration on the OPPO K13 Turbo Pro are pending **[needs device]**. See [`docs/AUDIT-25.md`](docs/AUDIT-25.md),
[`docs/HORIZON-LOCK.md`](docs/HORIZON-LOCK.md), [`docs/AI-IMAGING.md`](docs/AI-IMAGING.md),
[`docs/ORIENTATION-UX.md`](docs/ORIENTATION-UX.md).

**Shipped in v1.2.0 (Iterations 22–24):** Photo mode (dual-aspect stills, HEIC/Ultra HDR/DNG, dynamic zoom
guide map, smooth zoom, separate Photo/Video state, reversible PiP) and the orientation/geometry work
(isotropic horizon roll, single gravity-referenced device rotation, upright hysteresis, baked-ST Auto-rotation
fix). Burst / Bracketing / Night remain honestly gated. See [`docs/AUDIT-PHOTO-02.md`](docs/AUDIT-PHOTO-02.md),
[`docs/ITER23-RESEARCH.md`](docs/ITER23-RESEARCH.md), [`docs/ITER24-RESEARCH.md`](docs/ITER24-RESEARCH.md).

## License

[MIT](LICENSE) © 2026 MeYashverma. Built in the open.
