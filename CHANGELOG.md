# Changelog

All notable changes to TwinTake. Dates are UTC. The format loosely follows
[Keep a Changelog](https://keepachangelog.com/); versions follow semantic versioning.

## [1.3.0] — 2026-12-01

Engineered camera improvements on the existing architecture, shipped in the signed v1.3.0 APK (versionCode 4).
Pure logic unit-tested locally + CI (**346 tests**); framework/Compose compiled on CI. Camera/GL behavior is
device-dependent — **on-device quality on the OPPO K13 Turbo Pro (CPH2731) is still to be confirmed**, labeled
honestly per item rather than overclaimed.

> **Revised after on-device feedback:** auto-rotation was **removed** (camera locked to portrait) and the zoom
> enhancement was **overhauled** (full-sensor burst capture + a stronger honest detail stage). See *Removed*
> and *Changed* below.

### Added
- **Horizon Lock stabilization mode** — dedicated **Off / Standard / Horizon Lock** selector. Full-360°
  gravity-referenced horizon leveling with an exact dynamic inscribed-rectangle crop (`domain/HorizonLock.kt`,
  `domain/StabilizationMode.kt`); continuous unclamped roll in `GyroStabilizer`; dynamic crop in the shared
  preview/encoder cover-clip; persistent TopBar mode badge. Legacy `horizonLock` migrates to Standard.
  *Geometry tested; sensor→render pipeline needs device.* Docs: `HORIZON-LOCK.md`.
- **Multi-frame zoom enhancement** — honest **Off / Auto / Enhanced** control. Classical multi-frame
  super-resolution (`domain/MultiFrameSR.kt`, `domain/EnhanceMode.kt`, `photo/PhotoEnhancer.kt`): **full-sensor**
  burst capture, subpixel alignment, anti-ghost robust merge, true 2× SR reconstruction, then a multi-scale
  sharpen + clarity detail stage (`domain/DetailEnhance.kt`, stronger for Enhanced than Auto). Bounded memory
  (≤1400px working crop, ≤8 frames), cancellable, off-main-thread, graceful fallback, full-res original preserved
  with EXIF. No neural hallucination, no model download, no cloud. *Core tested; photographic quality needs
  device.* Docs: `AI-IMAGING.md`.
- Docs: `ITER25-RESEARCH.md` (OEM comparison matrix + feasibility), `AUDIT-25.md` (audit + verification report).

### Changed
- `PhotoProcessor` refactored to expose `processRegion` / `decodeUpright` / `encodeRegionJpeg` so the enhancer
  reuses the proven crop→grade→encode path (Ultra HDR gain map preserved). Single-frame behavior unchanged.
- `PhotoCaptureEngine` gains burst accumulation + bounded timeout; `CameraEngine.capturePhoto` supports
  `captureBurst` (RAW only on the first frame). Photo enhancement defaults to **Off** (no behavior change).
- **Zoom enhancement overhaul (revision):** the burst now captures **full sensor** (`applyFullSensorZoom`) and
  applies the zoom as a software crop, because a HAL-zoomed JPEG is already upscaled/soft and super-resolution
  cannot recover detail that isn't there. Added `DetailEnhance` (multi-scale Gaussian unsharp + mid-tone clarity)
  so the recovered detail is visible; Enhanced is stronger than Auto. Working budget 1200→1400px; non-base frames
  freed early for memory.

### Removed
- **Auto-rotation (by request after on-device testing):** the camera UI is **locked to portrait**
  (`screenOrientation="portrait"`). Removed the Iteration-25 per-icon rotation (`UiOrientation`,
  `LocalIconRotation`, animated `HudIconButton` glyph), the Iteration-24 landscape reflow
  (`LandscapeCameraHud`/`LandscapeModeChips`/`LandscapeLensChips` + `isLandscape` branches), and the gravity
  `OrientationEventListener` + inert `CameraUiState.quarterTurns`. Preview/recording upright math, the
  `rotationOffset` calibration, and Horizon Lock are retained (display rotation is the single source, 0 when
  locked). Docs: `ORIENTATION-UX.md`.

### Tests
- Net domain tests now **339** (+12 HorizonLock, +6 StabilizationMode, +13 MultiFrameSR, +7 EnhanceMode,
  +10 DetailEnhance; −6 UiOrientation removed). With 7 UI-state tests: 298 → **346**, all green on CI.

## [1.2.0] — 2026-12-01

### Added
- Designed **landscape HUD** (side rails + maximized viewfinder), adaptive to real window dimensions; both
  landscape directions and foldables/tablets; rotation never reopens the camera.
- **Photo mode**: dual-aspect stills (9:16 + 16:9) from one full-resolution frame; JPEG / HEIC (native or real
  software HEIF) / Ultra HDR / genuine RAW-DNG, each probed independently; gallery save + kept originals.
- Premium dependency-free **website** + reproducible screenshot pipeline (`tools/screens/`).

### Fixed
- Auto rotation on HALs that bake sensor rotation into the SurfaceTexture transform (display-referenced
  upright; baked-ST invariant unit-tested for rear 90° / front 270° across all four uprights).
- Isotropic horizon roll via gravity projection + screen-space rotation (square stays square at any tilt).

## [1.1.0]

### Added
- Iterations 13–20: pro manual controls, first-class focus, Photographic Styles, arc zoom ruler, wide-angle
  guide map, resizable PiP, independent Front/Back aspects, pause/resume, review/trim, thermal fallback.

## [1.0.0]

### Added
- Initial release: simultaneous 9:16 + 16:9 recording from the full sensor (each its own file), WYSIWYG
  preview, hardware-first stabilization, 0.5–100× zoom, project folders, review/export.
