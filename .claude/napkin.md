# Napkin Runbook

## Curation Rules
- Re-prioritize on every read.
- Keep recurring, high-value notes only.
- Max 10 items per category.
- Each item includes date + "Do instead".

## Execution & Validation (Highest Priority)
1. **[2026-12-01] No Android SDK/Gradle/Maven in sandbox** (only github/npm/PyPI hosts).
   Do instead: verify domain logic with local toolchain (`/tmp/jdktest/.../java` + Kotlin compiler
   from `/tmp/kjup/.../kotlin-jupyter-kernel-*-all.jar`, stdlib alongside, `-no-stdlib -no-reflect`);
   compile framework code against `/tmp/androidjar/android-35.jar`; run full build+tests on CI
   (`gh run watch`) and iterate on failures. Never claim a local APK build.
2. **[2026-12-01] Compose code cannot compile locally** (androidx artifacts unreachable).
   Do instead: keep Compose UI thin, push logic into `domain/` (pure, locally testable), let CI
   compile the UI. **CI logs/artifacts are on blocked hosts** (`gh run view --log-failed` and
   `gh run download` both EOF). Read errors via check-run ANNOTATIONS instead: the workflow emits
   `::error`/`::notice` lines; fetch with `gh api repos/MeYashverma/TwinTake/check-runs/<jobId>/annotations`
   (jobId == check_run id from `.../actions/runs/<runId>/jobs`). Helper: `/tmp/harness/ci_errors.sh <runId>`.
3. **[2026-12-01] Toolchain jars live in /tmp (not persisted).**
   Do instead: if missing after sandbox reset, re-fetch: `pip download jdk4py kotlin-jupyter-kernel
   --no-deps`, unzip both wheels, `gh api repos/Reginer/aosp-android-jar/contents/android-35/android.jar
   -H 'Accept: application/vnd.github.raw'`. NOTE the kotlin jars path can be `/tmp/kjup/run_kotlin_kernel/jars/`
   OR `/tmp/kjup/kj/run_kotlin_kernel/jars/` — `find /tmp/kjup -name kotlin-stdlib*.jar` to locate.
   Rebuild /tmp/harness scripts (JunitStub.kt, Runner.kt, run_domain_tests.sh, compile_framework.sh,
   ci_errors.sh) — they are NOT persisted either. Setup ~2 min.
4. **[2026-12-02] Sandbox reset can revert git HEAD to base commit d20122c while working-tree files
   persist (all show untracked).** Do instead: `git fetch origin <branch>`, then `git reset <remoteHead>`
   (mixed) to move the branch pointer forward to the remote; the working tree then diffs as ONLY the
   new session edits. Verify with `git diff --stat` before committing. Never re-clone or delete .git.

## On-Device Fixes & Viewfinder (2026-12-01 iteration)
1. **[2026-12-01] SAVE BUG ROOT CAUSE: encoder input surfaces were attached BEFORE
   `DualRecorder.start()` created the encoders → surfaces null → GL never drew to encoders →
   muxers never started → empty/missing files.** Do instead: in `CameraViewModel.startRecording`,
   call `rec.start()` FIRST, then `render.setEncoderSurfaces(rec.portraitSurface, rec.landscapeSurface)`,
   then `render.clock = rec`. `VideoEncoder.inputSurface` is created synchronously in `init`.
2. **[2026-12-01] Rotation math is CORRECT for standard Camera2** (rear sensorOrientation 90 →
   TexTransform 90° clockwise → upright; verified by hand + ST-flip composition). On-device 90°
   offset = device-specific HAL pre-rotation. Do instead: use the user calibration
   `AppSettings.rotationOffset` (Settings → Preview & video rotation: Auto/+90/+180/+270), applied
   in the ticker to BOTH preview and recordings. Don't "fix" TexTransform sign blindly.
3. **[2026-12-02] Viewfinder: Single Lens = ONE full-screen viewfinder (whole upright sensor, raw,
   fit-width) with translucent 9:16/16:9 crop guides (`FullSensorGuides`, Compose, never recorded);
   Front/Back = side-by-side Back|Front panels (`PreviewFrame` corner slivers + red recording border).**
   User REJECTED the tiny stacked previews — do NOT re-introduce them. `RenderParams.previewFullScreen`
   switches the GL path (`drawFullScreen` vs `drawBack`). Split view only in Front/Back + review.
   Preview is raw (no EIS warp/inset) so crop guides align; EIS goes to the recordings only.
4. **[2026-12-01] Front/Back = TWO separate 9:16 files** (back→portrait encoder, front→landscape
   encoder sized portrait via `DualRecorder(frontBack=true)`), NOT a PiP composite.
   `FormatSelection` forces landscape=HD in FRONT_BACK so both always record. Review labels
   Back/Front via `ReviewPayload.frontBack`. PiP composite + `pipCorner` removed.
5. **[2026-12-01] landscapeRes OFF persistence bug FIXED**: decode used `?: HD` which conflated
   stored "OFF" (→null) with absent key. Do instead: `when(raw){null->HD; "OFF"->null; else->valueOf}`.

## Iteration 3 — device bug batch (2026-12-02), CI 46813476354 green, 81 tests
1. **Orientation**: rotation = SENSOR_ORIENTATION + LENS_FACING + Display.getRotation() (ViewModel
   `displayRotationDeg()` via WindowManager.defaultDisplay). `domain/Orientation.stRotationDegrees`
   detects a rotation already baked into the SurfaceTexture matrix (dominant off-diagonals) and
   `TexTransform` subtracts it → upright on standard AND pre-rotating HALs. Front mirror + independent
   front/back transforms. Calibration `rotationOffset` kept as fallback. Tests in OrientationTest.
2. **Manual controls = compact tab bar** (`ManualDrawer`, enum ManualTab EV/Temp/Tint/ISO/Shutter/Blur,
   one active DialSlider + Reset). Wiring already correct: updateManual → engine.setManual → applyManual
   sets CONTROL_AE_EXPOSURE_COMPENSATION / SENSOR_SENSITIVITY / SENSOR_EXPOSURE_TIME / COLOR_CORRECTION_GAINS
   + setRepeatingRequest; blur → shader. Don't rewrite the wiring, it works.
3. **Thermal thresholds**: banner >= SEVERE only; fallback >= CRITICAL; safe-stop >= EMERGENCY.
   NONE/LIGHT/MODERATE silent (fixes cold-launch nag). `ThermalMonitor` companion; ViewModel.onThermal
   uses message()/needsFallback()/needsSafeStop() so it propagates automatically.
4. **Zoom mini viewfinder at >=15x** (ZoomModel.showPipTracker changed > to >=). `RenderThread.drawTracker`
   draws the 1x wide feed (FULL crop, glScale=1, no EIS) in a top-left inset + amber tracking box via
   `FrameProgram.drawSolid` (uSolid/uSolidColor shader branch). trackerZoomFraction = 1/zoom.
5. **Stabilization at 4K60**: prefer CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION (API33+,
   `hasPreviewStabilization`), else ON, else OIS; set as SessionConfiguration.setSessionParameters.
   AOSP: hardware EIS only guaranteed <=1080p30, may report OFF at 4K60 → gyro EIS crop carries it.
   EIS headroom: `RenderParams.eisInset` = EisMath.margin, `TexTransform` insets crop so warp/roll never
   exposes black edges. Applied to recordings (drawBack), NOT the raw full-screen preview.

## Domain Behavior Guardrails
1. **[2026-12-01] Dual-format crop rule (ContentCam parity)**: portrait = full sensor height,
   width=height×9/16; landscape = full sensor width, height=width×9/16. Neither is a crop of the
   other. Do instead: use `domain/CropGeometry.kt`, never derive one format from the other.
2. **[2026-12-01] Never offer unsupported hardware combos.** Do instead: resolve every requested
   format/fps/lens-mode through `domain/FormatSelection.kt` against probed capabilities; disable
   with a one-line reason banner (concurrent needs API 30 + declared pair; 4K60 needs encoder +
   stream support).
3. **[2026-12-01] Overlays (grid/crosshair/level/framing guides/teleprompter) are Compose-only,
   never drawn into encoder surfaces.** Do instead: GL draws only camera content + creative
   effects (blur/sharpen/PiP composite); guides live in `ui/camera/components/Overlays.kt`.
4. **[2026-12-01] One GL thread owns the EGL context; encoders drain on separate threads;
   muxers are synchronized.** Do instead: follow `gl/RenderThread.kt` ownership; never call
   MediaCodec from the GL thread except `signalEndOfInputStream` via recorder API.
5. **[2026-12-01] Timestamps: t0 = first camera frame (CLOCK_MONOTONIC); audio PTS from
   AudioRecord clock − t0 − pausedDuration; timelapse = synthetic PTS, no audio.**
   Do instead: route all PTS math through `record/DualRecorder.kt` helpers; test in domain.

## Architecture Conventions
1. **[2026-12-01] Single `:app` module, manual DI (`AppContainer`), no Hilt/nav/ExoPlayer.**
   Do instead: add code under `com.twintake.camera.{domain,camera,gl,record,data,ui}`; keep
   Android-free logic in `domain/` with JUnit tests in `app/src/test/`.
2. **[2026-12-01] minSdk 29 / target+compile 35; API 30 features guarded (`Build.VERSION`).**
   Do instead: zoom ratio + concurrent cameras behind SDK checks with crop-region / single-lens
   fallbacks.
3. **[2026-12-01] Known limits get `shortcut:` comments** (ponytail). Do instead: mark
   approximations (radial blur ≠ depth blur, sharpen ≠ true SR, no MP4 crash-finalize) and list
   them in docs/ARCHITECTURE.md §Limitations.

## User Directives
1. **[2026-12-01] Full feature spec is the contract** (dual record, 100x zoom + PiP tracker,
   manual dials, pro HUD, thermal, review+trim, settings list). Do instead: implement all of it;
   where hardware can't deliver, degrade gracefully with explanation — never fake data.
2. **[2026-12-01] Research before code; maintain memory; final report.** Do instead: keep
   docs/RESEARCH.md + docs/ARCHITECTURE.md current; end delivery with findings/decisions/tests/
   limits report.
