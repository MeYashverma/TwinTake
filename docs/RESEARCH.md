# TwinTake — Research Findings

Date: 2026-12-01 · Phase: pre-implementation research (mandatory phase completed before coding).

## 1. Competitor analysis — ContentCam (Play Store, `app.contentcam.android`)

Source: Play Store listing, contentcam.app/support FAQ, vendor blog (fetched 2026-12-01).

What ContentCam actually does (verified, not assumed):
- **Single Lens**: one camera streams the **full 4:3 sensor**; portrait keeps the *full height*,
  landscape keeps the *full width*. Neither file is a crop of the other — both are crops of the
  sensor. Each file encoded independently (HEVC on iOS; 1080×1920 + 1920×1080, or 4K equivalents).
- **Front & Back**: concurrent front+rear capture, **HD up to 30fps**, requires
  `CameraManager.getConcurrentCameraIds()` support; selfie always vertical. Saves separate files,
  optional PiP/split combine afterwards.
- Independent HD/4K per format; 24/25/30/50/60 fps where hardware allows.
- Manual exposure/WB/ISO/shutter, tap-to-focus, press-hold AE/AF lock.
- Teleprompter (speed/size/mirror), timelapse 0.5–30s intervals (10x–900x), guides (grid, level,
  crosshair), audio meter that pulses red on clipping, storage estimator, thermal warnings +
  auto-stop, crash recovery, projects/scenes/takes, synced side-by-side review + frame trim.
- Premium gating: 4K, 60fps, Front&Back, manual controls, blur, teleprompter, timelapse, trim.
- User complaints in reviews: **no pause/resume** (repeatedly requested), wants audio limiter.

### Gap TwinTake can own (founder-skill positioning)
| Gap | TwinTake answer |
|---|---|
| Zoom is basic (buttons/pinch/dial, no reach spec) | 0.5x–100x with PiP tracker + zoom-lock EIS |
| No pause/resume (top review request) | Pause/resume with PTS offset (implemented) |
| Stabilization is a black box | OIS + gyro-assisted EIS + horizon lock, explicit margins |
| No pro HUD (audio clip pulse is there, thermal banner is there) | Full pro HUD: live RES/FPS pill, storage time, thermal fallback |
| Paywalled basics | All features free (open-source repo) |

Substitutes users have today: shoot twice (loses the moment), shoot 4:3 and crop in post
(slow, quality loss), Samsung Director's View (baked-in PiP, no separate files on most models).

## 2. Platform / API research

- **Concurrent cameras** (API 30+): `getConcurrentCameraIds()` returns sets; a device with no
  front+back pair *cannot* do it — enforced by camera service below app level. Must probe
  `isConcurrentSessionConfigurationSupported()`; concurrent streams are typically limited
  (HD/30 is the safe guarantee, matches ContentCam). → Front/Back mode disabled with a plain
  explanation when unsupported. (AOSP Internals ch.64; ContentCam blog; Xlythe/CameraView#111.)
- **Zoom**: `CONTROL_ZOOM_RATIO` (API 30+) on logical multi-cameras switches physical lenses
  automatically and supports <1.0 (ultrawide). Below API 30: `SCALER_CROP_REGION` centered crop,
  1x floor. `CONTROL_ZOOM_RATIO_RANGE` gives the max. 100x is always digital beyond optical max.
- **Stabilization**: `LENS_OPTICAL_STABILIZATION_MODE_ON` (OIS) +
  `CONTROL_VIDEO_STABILIZATION_MODE_ON` (hardware EIS, mutually exclusive with OIS on many HALs;
  preview stabilization variant API 33+). Software EIS: gyro/rotation-vector → small-angle warp
  inside a crop margin (10–20%). Horizon lock from rotation-vector roll. True multi-frame
  super-resolution is out of scope for a realtime phone pipeline → detail-enhancement sharpen
  pass at high digital zoom, documented honestly.
- **Dual output**: Grafika (`google/grafika`) patterns verified: camera → `SurfaceTexture`
  (OES) → EGL context → draw to N `MediaCodec.createInputSurface()` window surfaces with
  `eglPresentationTimeANDROID` timestamps → per-encoder drain threads → `MediaMuxer`.
  `signalEndOfInputStream()` for clean EOS. One GL thread owns the context; encoders drain on
  their own threads.
- **Thermal**: `PowerManager.addThermalStatusListener` (API 29+). MODERATE→banner,
  SEVERE→fallback (60→30fps, 4K→HD) applied at next take, EMERGENCY→safe-stop recording.
- **Storage**: scoped storage (minSdk 29) → `MediaStore.Video` with `IS_PENDING`,
  `MediaMuxer(FileDescriptor)` on the pending item's seekable FD. No legacy permission branch.
- **Trim without re-encode**: `MediaExtractor` → `MediaMuxer` sample copy between sync frames.
- **Audio**: `AudioRecord` PCM → AAC `MediaCodec` (buffer input), peak/RMS metering, same
  encoded samples fed to both muxers. `AudioRecord.getTimestamp()` and camera
  `SENSOR_TIMESTAMP` share CLOCK_MONOTONIC → sync by first-frame t0.
- **minSdk 29** (Android 10): thermal API unconditional, scoped storage only, ~97% of active
  devices in 2026. API 30 features (zoom ratio, concurrent) guarded at runtime.

## 3. Skills & resources inspected (original repos, actual SKILL.md files)

| Resource | Verdict | Applied |
|---|---|---|
| anthropics/skills `frontend-design` | Relevant | Token-first design, restraint, plain-language copy, no generic-AI tells; one memorable element (the dual-framing viewfinder), quiet everything else |
| DietrichGebert/ponytail | Relevant, active | Smallest complete change; single module; no Hilt/nav/ExoPlayer deps; tests for risky logic; `shortcut:` comments for known limits |
| blader/napkin | Relevant, active | `.claude/napkin.md` curated runbook maintained across sessions |
| Jakeschincariol/founder-skill (`founder-competitors`) | Relevant | Competitor table above, gap-based positioning, feature priority by user value |
| vercel-labs/agent-skills `web-design-guidelines` | Transferable a11y rules | ≥48dp targets, labels on icon buttons, tabular numerals for timer/zoom, visible states, reduced-motion respect |
| Leonxlnx/taste-skill | Web-specific | Principles only (real content, no decoration, motion answers actions); browser gates not applicable to native Android |
| pbakaus/impeccable | Web design system | Token discipline idea only; its paper/gold palette is wrong for a camera HUD |
| nextlevelbuilder/ui-ux-pro-max | Web CLI tool | Not installed (CLI for web stacks); principles overlap with frontend-design |
| thedotmack/claude-mem | Claude Code plugin (hooks runtime) | **Not compatible** with this environment; napkin + docs/ cover persistent memory instead |

## 4. Environment constraints (this sandbox)

- No Android SDK / Gradle / Maven access (only github.com, codeload, api.github.com, npm, PyPI).
- Local verification toolchain assembled: JDK 25 runtime (PyPI `jdk4py`) + Kotlin compiler
  (embedded in PyPI `kotlin-jupyter-kernel` fat jar) + AOSP `android.jar` API 35
  (Reginer/aosp-android-jar via GitHub API). → domain + framework code compiles locally.
- **Full build + unit tests run on GitHub Actions CI** (`.github/workflows/build.yml`), which has
  real SDK/Gradle/Maven access; APK uploaded as artifact. This is the authoritative verification.

## 5. Key technical risks & decisions

1. **4K60 dual-encode** exceeds many SoCs → capability probe (encoder list + camera stream map);
   unsupported combos disabled in the drawer with a one-line reason. Never offer what the phone
   can't deliver (ContentCam's own rule).
2. **OIS+EIS conflict**: some HALs reject both → request video EIS first, fall back to OIS,
   always keep software gyro EIS in GL as the baseline.
3. **MediaMuxer crash recovery**: MP4 can't finalize after process death → record to pending
   MediaStore items, delete orphaned pending items on next launch (honest limit; fragmented MP4
   is the future upgrade).
4. **Concurrent mode thermal cost**: two sensors + two encoders → force HD/30, monitor thermal.
5. **Timestamp sync** across two muxers + audio: single t0 from first camera frame; pause
   offsets accumulated; timelapse uses synthetic PTS and no audio.

## 6. Iteration 15 root-cause research (2026-12-01)

- **4K fast-forwarded opening**: not main-thread lag. The encoder's first *encoded* frame lags the GL
  time origin during 4K warmup, so the first muxed video PTS is large while audio starts near 0 — an
  initial A/V offset players render as fast-forward/skip. Fix: re-anchor the muxer origin to the first
  written video sample (`PtsAnchor`), shift video+audio by that constant, gate the GL clock on encoder
  validity. Reference: Android MediaCodec surface-input encoders may drop/lag startup frames; MediaMuxer
  requires all tracks before `start()` and cannot add tracks afterward.
- **Duplicate review audio**: two `MediaPlayer`s started together; each MP4 has one AAC track, so the
  duplication is playback-side. Fix: mute the secondary player. Recording audio pipeline untouched.
- **Level gimbal lock**: `SensorManager.getOrientation` roll degenerates near pitch ±90°. A gravity
  projection onto the screen plane (`atan2(-R[6], R[7])` from the rotation-vector matrix) is robust at
  all pitches; remap by display rotation for portrait/landscape parity.
- **Guide map**: a centered `1/zoom` box offset by gyro is not real tracking. The effective crop must be
  derived from the actual sampler chain (guard inset, digital zoom, EIS warp, roll, cover-clip, overview
  cover-fit). The single-texture wide overview is genuine because hardware zoom is pinned at min while
  the map is active — no second stream needed.
- **1080p60 false denial**: probing only the largest output size (a 30 fps 4:3 buffer) masks a 60 fps
  1080p buffer; probe every size's `getOutputMinFrameDuration` and check fps across all qualifying sizes.
