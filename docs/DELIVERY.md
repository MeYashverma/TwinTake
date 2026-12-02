# TwinTake — Delivery Report

**One take, two files.** A complete, professional Android camera app in Kotlin + Jetpack Compose
that records Portrait (9:16) and Landscape (16:9) simultaneously, with pro stabilization, 0.5x–100x
zoom, manual controls, a pro HUD, thermal protection, concurrent Front/Back, and side-by-side review.

## 1. Verification (authoritative)

- **CI build: GREEN.** `.github/workflows/build.yml` → `:app:assembleDebug` + `:app:testDebugUnitTest`.
- **Unit tests: 76 passed, 0 failed, 0 errors, 0 skipped** (confirmed via CI check-run annotation).
- **APK artifact:** `TwinTake-debug-apk` (~14.4 MB) produced on every push (GitHub Actions → Artifacts).
- **Local verification:** domain logic compiled + executed (76/76) with a sandbox JDK + Kotlin
  compiler; all framework code (`camera/`, `gl/`, `record/`, `data/`) compile-checked against AOSP
  `android.jar` API 35. This caught and fixed a real API-name bug before CI.
- Camera/GL behavior needs a physical device — CI has no camera. Full smoke checklist in `docs/TESTING.md`.

## 2. Research findings (see `docs/RESEARCH.md`)

- **ContentCam** (Play Store) verified: Single Lens uses the full 4:3 sensor — portrait keeps full
  height, landscape full width; neither is a crop of the other. Front/Back is HD/30 and needs
  `getConcurrentCameraIds()` support. Top user request: **pause/resume** (implemented here).
- **Platform:** concurrent cameras (API 30+, hardware-declared pairs only), `CONTROL_ZOOM_RATIO`
  (API 30+, auto lens switching, <1 ultrawide), OIS/video-EIS mutual exclusion on many HALs,
  `PowerManager` thermal (API 29+), Grafika GL→MediaCodec dual-output pattern, scoped-storage
  pending MediaStore items, lossless `MediaExtractor`→`MediaMuxer` trim.
- **Skills inspected (original SKILL.md files):** anthropics `frontend-design` (token-first,
  restraint, plain copy), `ponytail` (YAGNI, smallest complete change, tests for risky logic,
  `shortcut:` comments), `napkin` (curated runbook — `.claude/napkin.md`), `founder-competitors`
  (gap-based positioning), vercel `web-design-guidelines` (a11y: 48dp targets, labels, tabular nums).
  `taste-skill`/`impeccable`/`ui-ux-pro-max` are web-specific (principles only); `claude-mem` is a
  Claude Code plugin incompatible with this environment (napkin + docs cover memory instead).

## 3. Architecture & design decisions (see `docs/ARCHITECTURE.md`)

- Single `:app` module, manual DI (`AppContainer`), **no Hilt / Navigation / ExoPlayer** (ponytail).
- `domain/` is pure Kotlin (zero Android deps) and unit-tested; framework + Compose layers are thin.
- Pipeline: Camera2 → `SurfaceTexture`(OES) → one GL thread → crop/warp per output → two
  `MediaCodec` surface-input encoders + shared AAC → two `MediaMuxer` MP4 files. Overlays are
  Compose-only and **never recorded**.
- minSdk 29 / target 35; API-30 features guarded with crop-region / single-lens fallbacks.
- Dark-first instrument-panel design: one functional accent (record red), quiet everything else,
  the dual-framing viewfinder as the single memorable element.

## 4. Implemented features (all spec items)

| Area | Status |
|---|---|
| Simultaneous 9:16 + 16:9 (dual GL/MediaCodec/MediaMuxer) | ✅ |
| Independent Portrait HD/4K, Landscape HD/4K/Off, 24/30/60 fps | ✅ |
| Dual-framing viewfinder guides (translucent, both crops) | ✅ |
| Single Lens / Front-Back concurrent toggle | ✅ (probe-gated) |
| OIS + gyro EIS + horizon lock (to 4K60 where supported) | ✅ |
| 0.5x–100x zoom: dial + pinch + presets, lens switching + digital | ✅ |
| PiP wide tracker >15x + framing rect; zoom-lock 50x+ | ✅ |
| Top bar: RES/FPS pill, flash, teleprompter, timelapse, flip, settings | ✅ |
| Project folder pill + storage-time estimate | ✅ |
| Manual dials: EV/Temp/Tint/ISO/Shutter/Blur + Reset all | ✅ |
| Grid / Crosshair / Level overlays (never burned in) | ✅ |
| Audio level meter (red pulse on clip) | ✅ |
| Thermal banner + auto fallback + emergency safe-stop | ✅ |
| Side-by-side review + synced scrub + lossless trim + export | ✅ |
| Settings: all 7 toggles + overlays/timelapse/countdown/theme selectors | ✅ |
| Pause/resume (top ContentCam request) | ✅ bonus |
| Graceful hardware fallbacks with plain-language reasons | ✅ |

## 5. Known limitations (honest, `shortcut:`-marked)

1. Cinematic Blur is a radial lens-style approximation, not depth segmentation.
2. High-zoom "super-resolution" is a detail-enhancement sharpen pass, not multi-frame SR.
3. MP4 can't finalize after a process crash → orphaned pending items cleaned on next launch.
4. Concurrent Front/Back capped HD/30 (platform guarantee); probe may allow less.
5. Horizon lock clamps at ±15° (crop-margin budget).
6. GL rotation sign convention may need a one-line per-device-class flip after on-device testing
   (structure is orientation-agnostic; documented in `gl/TexTransform.kt` + `docs/TESTING.md`).

## 6. Future recommendations

- Fragmented-MP4 interim files for true crash recovery.
- Depth-based portrait blur (Depth API / segmentation) and multi-frame SR zoom.
- Device-orientation-aware preview rotation + per-device GL rotation calibration table.
- `isConcurrentSessionConfigurationSupported()` probe for stricter Front/Back gating.
- Audio limiter / noise gate (another ContentCam user request).
- Library screen for browsing/reordering takes; share sheet; favourite flag.

## 7. How to build & run

```bash
./gradlew :app:assembleDebug      # APK
./gradlew :app:testDebugUnitTest  # 76 tests
```
Or download the `TwinTake-debug-apk` artifact from the latest green GitHub Actions run.
Install on a physical Android 10+ phone, grant camera + mic, and record.
