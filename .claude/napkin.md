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
   --no-deps`, `gh api repos/Reginer/aosp-android-jar/contents/android-35/android.jar -H 'Accept:
   application/vnd.github.raw'`. Setup takes ~1 min.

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
3. **[2026-12-01] Viewfinder = two live previews showing exact output framing (ContentCam-style),
   NOT full-sensor-with-guides.** `RenderThread.setPreviewSurfaces(a,b)`: A=portrait/back,
   B=landscape/front. Single Lens stacks 9:16 over 16:9; Front/Back = side-by-side Back|Front.
   SurfaceView can't be Compose-clipped → `PreviewFrame` paints CameraBlack corner slivers +
   hairline border (red while recording). Guides are per-panel Compose, never recorded.
4. **[2026-12-01] Front/Back = TWO separate 9:16 files** (back→portrait encoder, front→landscape
   encoder sized portrait via `DualRecorder(frontBack=true)`), NOT a PiP composite.
   `FormatSelection` forces landscape=HD in FRONT_BACK so both always record. Review labels
   Back/Front via `ReviewPayload.frontBack`. PiP composite + `pipCorner` removed.
5. **[2026-12-01] landscapeRes OFF persistence bug FIXED**: decode used `?: HD` which conflated
   stored "OFF" (→null) with absent key. Do instead: `when(raw){null->HD; "OFF"->null; else->valueOf}`.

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
