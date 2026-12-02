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
3. **[2026-12-02] Viewfinder history.** Batch 3 made Single Lens ONE full-screen raw-sensor viewfinder
   with crop guides and reserved split for Front/Back. **[SUPERSEDED by Iteration 4]** The user now
   wants BOTH PiP and Split layouts in BOTH modes via a Layout Switcher. `previewFullScreen` /
   `drawFullScreen` / `FullSensorGuides` are removed/unused; GL now draws each output's exact crop into
   each surface and Compose shapes the layout. Do NOT re-introduce the full-screen-only rule.
4. **[2026-12-01] Front/Back = TWO separate 9:16 files** (back→portrait encoder, front→landscape
   encoder sized portrait via `DualRecorder(frontBack=true)`), NOT a PiP composite.
   `FormatSelection` forces landscape=HD in FRONT_BACK so both always record. Review labels
   Back/Front via `ReviewPayload.frontBack`. PiP composite + `pipCorner` removed.
5. **[2026-12-01] landscapeRes OFF persistence bug FIXED**: decode used `?: HD` which conflated
   stored "OFF" (→null) with absent key. Do instead: `when(raw){null->HD; "OFF"->null; else->valueOf}`.

## Iteration 3 — device bug batch (2026-12-02), CI 46813476354 green, 81 tests
1. **Orientation**: rotation = SENSOR_ORIENTATION + LENS_FACING + Display.getRotation() (ViewModel
   `displayRotationDeg()` via WindowManager.defaultDisplay). Front mirror + independent front/back
   transforms. Calibration `rotationOffset` kept as fallback. Tests in OrientationTest.
   **[SUPERSEDED by Iteration 4]** The batch-3 `stRotationDegrees` + *subtraction* approach produced a
   180° upside-down preview on the user's phone (wrong sign). Do NOT reintroduce subtraction — see the
   baked-rotation detector below.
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

## Iteration 4 — orientation/lifecycle/ContentCam layouts (2026-12-02), CI 46818128596 green, 81 tests
1. **Orientation FIX (180° upside-down)**: read `getTransformMatrix` FIRST. `Orientation.stHasBakedRotation(st)`
   = offDiag(max|st[1]|,|st[4]|) > diag(max|st[0]|,|st[5]|) && offDiag>=0.5 (pure flip/scale is diagonal;
   baked 90/270 makes off-diagonals dominate). `appliedRotation(desired,baked,calibration)` =
   norm((baked?0:desired)+calibration). NO subtraction, NO stacking SENSOR_ORIENTATION on a baked matrix,
   NO manual `1-v` (ST supplies the Y-flip; quad UVs standard 0..1). `TexTransform.build(...,calibration)`
   uses it. MP4: GL bakes upright pixels → `VideoEncoder` sets `KEY_ROTATION=0` explicitly. Don't revert.
2. **GL contract**: RenderThread always draws the EXACT output crop filling each surface; Compose shapes
   surfaces to output aspect + decides layout. `setPreviewSurfaces(a,b)` (a=portrait/back, b=landscape
   (Single) or front (Front/Back)). previewB is NOT gated by landscapeEnabled (mini always shows).
   `RenderParams.rotationOffset` + `previewSwapped` (tracker rides the main surface). Encoders gated by
   FrameClock.pts; EIS inset on recordings only.
3. **Camera2 lifecycle**: open/close serialized on camera thread under `synchronized(lock)` + `isClosing`.
   `repeat()` guards every setRepeatingRequest with isClosing/session-null + try/catch
   (IllegalStateException|CameraAccessException) → sets `needsReopen`, no error spam. onDisconnected/
   onError → `releaseDeviceLocked` + needsReopen. VM `onActivityResume`/`onActivityPause` (LifecycleEventObserver
   in CameraScreen + onDispose close); re-open only if `closedByPause || engine.needsReopen` (never race
   the initial open). `appInForeground` idles the ticker when backgrounded.
4. **Thermal cold-launch**: VM `thermalGraceUntilMs = now+8000`; onThermal suppresses banner during grace
   (safety fallbacks still act). Thresholds unchanged (SEVERE/CRITICAL/EMERGENCY).
5. **ContentCam layouts**: `PreviewLayout{PIP,SPLIT}` in CameraUiState; VM `toggleLayout`. Layout Switcher
   in BottomControls right of Record, before Projects (VideoLibrary). Yellow AE/AF LOCK badge at viewfinder
   top; tap-and-hold toggles. TimeFormat.storageDuration → "20h 23 min". FullSensorGuides defined but UNUSED.
   **[SUPERSEDED by Iteration 5]** The batch-4 `previewSwapped`/`swapPreview` "3rd mode" and the
   per-layout MainPreview/PipMini/SplitPanels (which recreated SurfaceViews on toggle → black frames) are
   removed. See Iteration 5 for the persistent-surface 2-mode design.

## Iteration 5 — rendering/layouts/stabilization (2026-12-02), CI 46822871022 green, 86 tests
1. **Center-crop (no stretch)**: `CropGeometry.coverToAspect(crop,sensorW,sensorH,rotation,surfaceW,surfaceH)`
   shrinks the longer output axis about the crop center so the sampled region's screen aspect == surface
   aspect. `RenderThread.drawBack/drawFront` apply it to EVERY feed (previews + encoders, back + front)
   before TexTransform. Use `rotation + rotationOffset` for the swap test. No-op when aspects already match.
2. **Zero-black layout toggle**: the two preview SurfaceViews are PERSISTENT (always composed in
   `PreviewStage`); PiP<->Split only changes their Geo (offset/size). `attachPreviewA/B` skip if the same
   Surface object; `RenderThread.setPreviewSurfaces` tracks previewASurface/previewBSurface and only
   recreates an EGL window on a genuinely new Surface. WindowSurface.makeCurrent re-queries EGL size each
   frame. Camera2 session is NEVER touched on toggle. Stage rect measured via onGloballyPositioned +
   boundsInRoot on the HUD center spacer; geometry helpers containGeo/miniGeo/stackedGeo/sideBySideGeo (px).
3. **Exactly 2 modes**: removed previewSwapped/swapPreview. PiP expand icon (OpenInFull) → toggleLayout
   (Mode1<->Mode2), NOT re-center. Single PiP mini default middle-right of stage, draggable (clamped).
   Single Split stacked 9:16/16:9; Front/Back Split side-by-side. Mini uses setZOrderMediaOverlay(true).
4. **Zoom bar**: `ZoomBar` (ZoomControls.kt) — remaining-time Text ABOVE pills; ruler (DialSlider) in
   AnimatedVisibility, auto-show on any state.zoom change (LaunchedEffect(state.zoom), skip first), hide
   2s after last change. Added `androidx.compose.animation:animation` dependency. Tracker moved to
   upper-right (x=width-bw-margin, topMargin=12% height) so it clears the top bar + middle-right PiP.
5. **Gyro EIS**: GyroStabilizer subscribes TYPE_GYROSCOPE FASTEST + ROTATION_VECTOR FASTEST. Warp dx/dy from
   rotation-vector low-pass (correct sign, drift-free); gyro roll for high-freq roll. Rate-independent
   alpha = EisMath.alphaForDt(dt, timeConstantSeconds(zoom,zoomLock,ultra)); damping grows with zoom + ultra.
   Applied to preview AND recordings (shared RenderParams eisDx/eisDy/eisInset/rollDeg). `ultraStabilization`
   AppSettings + Settings toggle. Don't switch dx/dy to raw integrated gyro yaw/pitch (sign inverts with tilt).
6. **Hardware stab + FPS lock**: applyStabilization = PREVIEW_STABILIZATION(API33+) > video ON (+OIS if
   hasOis) > OIS. `LensCapabilities.aeFpsRanges` + `bestFpsRange(target)` (prefer [fps,fps]); CameraEngine.lockFps
   uses it instead of Range(fps,fps). GL paced by onFrameAvailable + eglPresentationTime = ST timestamp
   (preview) / clock-mapped PTS (encoder).

## Iteration 6 — launch-crash fix (2026-12-01), CI 46827430050, 86 tests, commit b7239ea
Crash ~1s after launch at camera preview + GL init. Root cause: uncaught `check()` IllegalStateException
in WindowSurface/EglCore when Compose SurfaceViews settle/recreate (window creation was outside try/catch
on the GL thread) + `updateTexImage()` running with a destroyed preview window still current (native crash).
1. **GL never throws**: WindowSurface ctor yields EGL_NO_SURFACE if !surface.isValid; `isValid` = EGL window
   alive && surface.isValid; `makeCurrent():Boolean` (re-query dims, >0 required); `swap` try/catch; release
   runCatching. EglCore.createWindowSurface returns EGL_NO_SURFACE (no check); makeCurrent():Boolean;
   `makePbufferCurrent()`. RenderThread `safeWindow()` at EVERY window-creation site; drawBack/drawFront
   `if(!win.makeCurrent()) return`; drawFrame makes pbuffer current BEFORE updateTexImage (back+front
   runCatching) and restores pbuffer in finally. Single EGLContext + one input ST/camera, sequential outputs.
2. **Camera2 guards**: open() whole body try/catch -> onError + needsReopen; lockFps early-return if
   aeFpsRanges empty + runCatching; applyStabilization sets ONLY advertised values (canEis=hasVideoEis||
   hasPreviewStabilization; hasOis) inside try/catch -> template defaults. OFF writes VIDEO_OFF only if
   canEis, OIS_OFF only if hasOis. ON: PREVIEW_STAB(API33+) > VIDEO_ON(+OIS_ON iff hasOis) > OIS_ON alone.
3. **Gyro/permissions**: gyro+RV on dedicated TwinTake-Gyro HandlerThread (not main), warp @Volatile,
   null-sensor ?.let. CameraEngine.open checks CAMERA; CameraViewModel.openCamera hard-gates CAMERA+RECORD_AUDIO.
   render.start() is a permission-free pbuffer warm-up inside try/catch (can't crash).
4. **Crash catcher**: TwinTakeApp.onCreate installs Thread.setDefaultUncaughtExceptionHandler FIRST ->
   filesDir/last_crash.txt (trace+device+version), delegates to system handler; probeCapabilities wrapped.
   MainActivity next-launch AlertDialog (scrollable monospace) + Copy; camera init HELD until dismissed
   (file deleted on dismiss) so it can't re-crash before the user copies the trace.
- **Don't reintroduce**: `check()`/throw in WindowSurface/EglCore window paths; window creation outside
  try/catch on GL thread; leaving a preview window current between frames; hardcoded FPS/stab values.
7. **[2026-12-01] Gyro SecurityException follow-up (commit 32962fa, CI 46829025580)** — crash dialog caught
   `registerListener(SENSOR_DELAY_FASTEST)` throwing SecurityException: API 31+ needs
   `HIGH_SAMPLING_RATE_SENSORS` (normal/install-time) for >200 Hz. Manifest now declares it;
   `GyroStabilizer.registerSafe()` try FASTEST -> catch SecurityException -> SENSOR_DELAY_GAME (~50 Hz,
   runCatching-wrapped) so start() can never throw into openCamera(). alphaForDt is rate-independent, so
   GAME-rate EIS still works. Never register FASTEST without the permission + fallback.

## Iteration 7 — 16:9 squash / reticle / gyro verify / HUD (2026-12-01), CI 46832604590, 93 tests, commit 58ef0e7
1. **Exact center-crop UV (never stretch)**: `CropGeometry.coverUvScale(inputAspect,outputAspect)` ->
   in<out: (1, in/out) crop top/bottom; in>out: (out/in, 1) crop left/right; about UV 0.5.
   `CropGeometry.screenAspect(crop,sW,sH,rot)` = screen aspect after rotation (90/270 swap).
   `Orientation.aspectRotation(desired,stHasBaked,cal)` = shader rot + (baked?90:0) so swap parity matches
   the ACTUAL on-screen orientation (fixes pre-rotating-HAL squash). `TexTransform.build(...,uvScaleX,uvScaleY)`
   prepends screen-space scale-about-0.5 to the quad (before rot/zoom/EIS/ST). drawBack/drawFront/tracker
   compute per viewport. REPLACED coverToAspect in render path (fn+tests kept). Invariant: in*sx/sy==out.
2. **Zoom reticle**: drawTracker now crisp YELLOW (1,0.92,0.20,1) rect, size = bw*(1/zoom) (smaller at 100x
   than 15x, min 6px), 2-4px edges + center dot. solidRect now takes r,g,b,a. Wide feed cover-fit to inset.
3. **Gyro EIS VERIFIED wired**: ticker(16ms) reads gyro.warp -> RenderParams.eisDx/eisDy/rollDeg + eisInset
   (EisMath.margin 12% base / 20% horizon-zoom) -> TexTransform crop.inset + translate + roll. Hardware
   CONTROL_VIDEO_STABILIZATION_MODE / LENS_OPTICAL_STABILIZATION_MODE on CaptureRequest in parallel. No change.
4. **HUD**: ZoomBar storage label `.padding(vertical=8.dp)` + maxLines=1/softWrap=false (never wraps into
   pills). miniGeo defY = stage.top + (stageH-h)*0.40 (raised above center, clears 30x/100x pills).
- **Don't reintroduce**: mapping a feed 1:1 into a mismatched-aspect viewport; coverToAspect with the
  requested (not effective) rotation; amber tracker; multi-line storage label overlapping pills.

## Iteration 8 — 16:9 squash FINAL + smoother EIS (2026-12-01), CI 46836865749, 94 tests, commit 1fbd59e
1. **16:9 bulletproof**: batches 5/7 failed because landscapeCrop is nominally 16:9 so the aspect
   correction was a no-op — distortion was INSIDE the sensor-crop+rotation+ST interaction (HAL-specific).
   FIX: landscape preview AND encoder now draw `TexTransform.FULL` with `p.rotationPortrait` (the SAME
   proven-correct upright path as the 9:16 main); drawBack's coverUvScale center-crops it to 16:9 in SCREEN
   space. No sensor-space ambiguity left; keeps wide landscape FOV (full sensor height horizontal); 1:1
   proportions guaranteed; WYSIWYG recording. Don't go back to landscapeCrop for the 16:9 render path.
2. **Smoother EIS**: warp=(smooth-current) carries raw `current` sensor noise as jitter. Added render-side
   low-pass of dx/dy/roll in ticker (EisMath.OUTPUT_SMOOTH_TAU=0.05s, alphaForDt at 16ms) — removes jitter,
   NO steady-state pan latency (constant offset passes through). Raised gyro timeConstantSeconds ~20%
   (base 0.26->0.32, tiers up). smoothWarpDx/Dy/Roll member state in VM. levelRollDeg still raw warp.
- **Don't reintroduce**: aspect-from-rotation prediction as the sole 16:9 fix; raw unsmoothed warp to GL.

## Iteration 9 — 16:9 viewport-clip FINAL + visible reticle (2026-12-01), CI 46840382398, 94 tests, commit 5e97d8a
1. **16:9 viewport-clip (guaranteed)**: square-grid test proved aspect-computation (batches 5/7/8) kept
   mismatching the device (full vertical height squeezed). NEW `RenderThread.drawLandscapeCrop`: render the
   EXACT 9:16 main content (portraitCrop + rotationPortrait + same zoom/EIS, uvScale=1) into a 9:16 VIRTUAL
   viewport (vw=win.width, vh=vw*16/9 >= win.height, vy=(win.height-vh)/2 negative) -> GL clips to the
   surface, leaving the center horizontal band = true top/bottom crop. Virtual viewport aspect == the
   aspect the main provably renders squares into, so squares stay square on ANY HAL. No aspect math /
   rotation parity / UV scale. Used for 16:9 preview mini + Split box + encoder (WYSIWYG). 16:9 now shares
   portrait horizontal framing (narrower than old full-sensor landscape FOV) — traded for correctness.
2. **Visible reticle 30x-100x**: literal 1/zoom box was a few px (invisible). Now frac=(0.6/sqrt(zoom))
   .coerceIn(0.07,0.40), boxW/H >= 20px, edges 3-5px, bright yellow (1,0.95,0.2) + center crosshair.
   Shrinks with zoom but always visible. drawTracker.
- **Don't reintroduce**: aspect-from-rotation/coverUvScale as the 16:9 crop mechanism; literal 1/zoom reticle.

## Iteration 10 — wider 16:9 FOV + larger Split top (2026-12-01), CI 46844284642, 95 tests, commit 86c0c21
Proportions confirmed fixed (batch 9 viewport-clip). Framing tweaks only:
1. **Wider 16:9**: drawLandscapeCrop now renders FULL sensor frame upright (wide horizontal FOV, more
   left/right, ContentCam) instead of portraitCrop. Same viewport-clip: virtual viewport aspect =
   screenAspect(FULL, sensorW, sensorH, aspectRot) (reliable — 9:16 main confirms rotation). General cover:
   if fullAspect<windowAspect -> vw=win.width,vh=vw/fullAspect (crop top/bottom); else vh=win.height,
   vw=vh*fullAspect (crop left/right); center vx/vy; GL clips. Undistorted, wider FOV. 9:16 keeps tall
   framing. WYSIWYG encoder. EIS inset still reserves ~12% edge.
2. **Split top larger**: stackedGeo = full-width 16:9 bottom (botCap=availH*0.38) + 9:16 top fills ALL
   remaining height (topH=availH-botH, topW=topH*9/16 clamp stageW). Taller top, no empty space.
- **Don't reintroduce**: cropping 16:9 from inside the 9:16 width (zoomed-in look); top=0.60 fixed fraction.

## Iteration 11 — no squeeze either view + hardware-first stab (2026-12-01), CI 46848620422, 96 tests, commit 3a392ab
1. **Unified drawCoverClip** for 9:16 main/encoder AND 16:9 mini/Split/encoder (removed drawBack/UV-scale).
   FULL upright frame -> virtual viewport matched to screenAspect(FULL,aspectRot) -> GL clips overflow.
   Window aspect decides crop: 9:16 (narrower) crops LEFT/RIGHT (full tall vertical, never squeezes wide
   feed sideways); 16:9 (wider) crops TOP/BOTTOM (full wide horizontal). Squares true in BOTH. Overflow
   clip keeps EIS edges outside window -> no black corners. tracker param draws on main only.
2. **Hardware-first stabilization**: new AppSettings.softwareEis (default false, key software_eis) +
   Settings SwitchRow. VM ticker: hwEis = lens.hasVideoEis||hasPreviewStabilization; useSoftwareEis =
   stabilization && gyro.available && (softwareEis || !hwEis). gyro.enabled=useSoftwareEis; warp targets
   0 when hardware-only; eisInset 0 then. Hardware VIDEO/OIS still follows master stabilization toggle.
   Default = hardware OIS+EIS only (rock-steady, no custom-gyro jitter/fighting/black-corner roll).
   Software gyro is opt-in or auto-fallback when no hw EIS. OUTPUT_SMOOTH_TAU low-pass kept for software.
- **Don't reintroduce**: drawBack/coverUvScale for back outputs; custom gyro warp on by default alongside
  hardware EIS; 9:16 squeezing the wide feed instead of left/right crop.

## Iteration 12 — edge-to-edge 16:9 mini + no black under stab (2026-12-02), CI 46853386252, 99 tests, commit 3fa9d8c
- User confirmed batch-11 proportions + wider 16:9 = ContentCam parity. Remaining: black LEFT strip on
  16:9 PiP mini + black borders/corners when stab/horizon moves frame.
- Root cause: cover-clip viewport overflows ONE axis only; 16:9's horizontal axis exact (0 headroom) so
  eisDx/roll expose cleared black left/corners; full-width 16:9 also samples sensor optical-black border
  cols; horizon roll fixed ±15 exceeded 0.20 margin capacity (~11.3°). PiP corner=0.dp so wedges were GL
  roll, NOT the PreviewFrame rounded mask.
- Fix drawCoverClip: guardInset=max(eisInset, EisMath.EDGE_GUARD_INSET=0.10) hides sensor borders + keeps
  warp inside active array; uniform viewport overscan EisMath.coverOverscan(dx,dy,roll,aspect,inset)
  =(1+2*exposure) on BOTH axes so exact axis headroom >= warp+roll sweep; at rest exposure=0.01 -> ~1.02
  (wide FOV preserved). Uniform scale keeps 1:1. Encoders same path (WYSIWYG).
- Fix GyroStabilizer.publish: rollCap=EisMath.rollCapacityDeg(margin)=min(15, maxRotationForMargin(margin));
  coerce roll to ±rollCap (both horizon + gyro branches).
- +3 EisMath tests = 99. Don't reintroduce: fixed ±15 roll ignoring margin; cover-clip with 0 headroom on
  exact axis; sampling FULL width without border guard.

## Iteration 13 — deep engineering audit (2026-12-02), branch arena/d15cba90, 116 local tests
Confirmed root causes + fixes (commits 6004626, 09f2dcc, 58398f6, +reliability/docs):
1. **Front/mirror freeze**: single-lens front opened with isFront=true → frontSurface null (only set in
   concurrent mode) → NO session → frozen preview. Fix: single-lens primary always isFront=false (feeds
   backTex/backSession); front mirror/rotation stay in RenderParams. Mirror/flip now instant.
2. **Manual dials unresponsive**: DialSlider pointerInput(enabled) captured STALE progress closure → drag
   deltas added to frozen base. Fix: rememberUpdatedState(progress/onProgress). Also coalesce
   CameraEngine.setManual (manualPending) so drags don't flood setRepeatingRequest.
3. **Focus**: added LENS_INFO_MINIMUM_FOCUS_DISTANCE probe (hasManualFocus), ManualState.focusMf/
   focusProgress, FocusMapping (diopters near0..far1), ManualDrawer Focus tab AF/MF + dial, engine
   applyManual sets AF_MODE_OFF+LENS_FOCUS_DISTANCE for MF else CONTINUOUS_VIDEO; FocusRing overlay on tap.
4. **4K UI lag**: ticker was on Main at 60Hz updating StateFlow every tick → constant recomposition. Fix:
   ticker on Dispatchers.Default; UI pushes throttled (zoom on change, level ~12Hz, elapsed 1Hz, audio
   ~10Hz). render.params @Volatile full-rate.
5. **60fps**: chooseStreamSize fell back to 4:3@30 when no 4:3@60 → fake 60. Fix: fall back to 16:9@60
   (1080p60/4k60) when fps>30 and no 4:3 candidate reaches rate. FormatSelection already gates unsupported.
6. **Zoom tracker**: was 1/sqrt(zoom) box. Now ZoomModel.trackerFraction=1/zoom (floor .02, ceil .5) true
   proportional + dark halo + crosshair + ZoomTrackerFrame rounded Compose overlay (matches GL geometry).
7. **Reliability**: startRecording blocked while STOPPING (rapid start/stop race clobbering surfaces);
   low-storage (<=5s) auto-stop+save (non-timelapse). displayCutoutPadding for notch safety.
- Constraints kept: no new deps, single module, overlays Compose-only never recorded, hardware-gated
  features never faked, cover-clip proportions untouched. Local harness re-bootstrapped (jdk4py + kotlin
  jupyter fat-jar compiler + android.jar blob + JUnit shim). ui/ still CI-compiled only.
- NOT device-verified here: front preview, dial feel, MF, 60fps metadata, 4K lag, tracker look — CI/unit
  only; user device retest required (checklist in docs/TESTING.md).

## Iteration 14 — audio/dynamic-tracker/record-start/slider (2026-12-02), PR#2 open, 120 local tests
1. **Silent recordings root cause**: video PTS=sensor ts; audio PTS=System.nanoTime. On REALTIME timestamp
   source (boottime) audioNs-t0 negative -> audioPtsUs null -> no audio written (track silent). Fix: probe
   SENSOR_INFO_TIMESTAMP_SOURCE (LensCapabilities.timestampRealtime); DualRecorder.nowNs()=elapsedRealtimeNanos
   (REALTIME) else nanoTime; pass to AudioCapture(clockNs); pause/elapsed use same clock. VM passes
   caps.back.timestampRealtime. AudioCapture: CAMCORDER/MIC x stereo/mono fallback + RECORDSTATE_RECORDING
   check; re-position shared ByteBuffer PER muxer so both files get audio.
2. **Dynamic tracker**: >=15x keep feed WIDE (hardware=min, digital GL zoom; total unchanged). trackerRect =
   1/zoom size + primary 9:16 aspect + center=0.5+EIS warp clamped -> moves with pan/stab, shrinks with zoom.
   RenderParams trackerCenterX/Y/Aspect; drawTracker uses rect; crosshair at rect center.
3. **4K start lag**: startRecording init (MediaStore+2x4K MediaCodec+AudioRecord+AAC+muxers) was on MAIN ->
   moved to Dispatchers.IO; logcat TwinTakeRec handles/encoders+audio/total ms.
4. **Slider direction**: DialSlider now conventional moving-thumb slider (static ruler); drag right=value up+
   thumb right; rememberUpdatedState + haptic onDragStart.
- Constraints: no new deps/streams; PR#2 kept open (no merge/release). NOT device-verified: audio audibility/
  sync, tracker feel, 4K timings, slider feel -> docs/TESTING.md checklist. commits 60b307c, 2ebae04, +docs.

## Iteration 15 — camera intelligence/playback/recording/viewfinder (2026-12-01), PR#2 open, 149 local tests
1. **P4 duplicate audio**: ReviewViewModel started BOTH MediaPlayers audible -> same scene audio twice.
   Fix: secondary (landscape/front) player muted setVolume(0,0); one audible stream. Recording audio untouched.
2. **P2 background playback**: players released only on new load()/onCleared. Fix: pausePlayback() (ON_PAUSE)
   + stopAndRelease() (DisposableEffect onDispose): cancel ticker, release both, detach surfaces, reset loadedKey.
   ReviewScreen LifecycleEventObserver + DisposableEffect. Navigation unchanged.
3. **P3 4K fast-forward IN FILE**: encoder warmup lags/drops first frames -> first muxed video PTS large vs audio
   near 0 -> A/V offset players render as fast-forward. Fix: Muxer PtsAnchor re-anchors origin to FIRST WRITTEN
   video sample; shift video+audio by that constant (no stretch); trim audio lead-in. DualRecorder monotonic PTS
   guard (+1us on duplicate). GL beginRecording attaches windows+clock atomically; clock advances only when an
   encoder window isValid. Instrumentation TwinTakeRec: per-frame ts/pts/dUs, encoder first out, muxer origin/drops.
   AudioCapture UNCHANGED. before/after table in AUDIT-15 is SCHEMATIC (no device).
4. **P5 guide map**: GuideMap.effectiveCrop = REAL sampler chain (guard inset, glScale, EIS warp, roll AABB, cover
   clip+overscan, overview cover-fit). Wide overview genuine (hw=min while map active, digital on same texture).
   Removed rejected ZoomModel.trackerRect + test. RenderParams trackerCenter/Aspect/ZoomFraction DELETED. 4px floor.
5. **P1 AF**: tapFocus one-shot AF_TRIGGER via capture() then repeating IDLE (was START in repeating -> hunting);
   skip during ACTIVE/PASSIVE_SCAN; respect CONTROL_MAX_REGIONS_AF (new probe). tapFocusPreview uses GuideMap.tapToSensor
   (live crop+zoom+warp+rotation, real panel aspect) not file crop. RenderThread.backBakedRotation exposed for HAL parity.
6. **P6 level**: LevelMath gravity-projection roll atan2(-R[6],R[7]) (no getOrientation gimbal lock), null near
   face-up/down; forDisplay remap quarterTurns*90+displayRot; angle-wrapping low-pass tau 0.08; numeric readout.
   GyroStabilizer publishes levelRoll/levelValid separate from EIS. EisWarp.levelValid added.
7. **P7 clipping**: slot B (mini/panel) now TextureView + clipToOutline rounded (TRUE content clip, corners reveal
   main preview); PreviewFrame fillCorners=false for B. Slot A stays SurfaceView. GL/encoders unchanged.
8. **P8 resizable PiP**: one detectTransformGestures (drag+pinch), double-tap reset; PipMath scale 0.6-2.2, width
   cap 0.70 stage; pipScale/pipOffsetX/Y in VM persist mode/orientation; miniGeo clamps on-screen.
9. **P9 independent aspects**: FrontBackAspect {BOTH_PORTRAIT,FRONT_WIDE,BACK_WIDE}; backAspect/frontAspect; PiP main=
   backAspect, mini=frontAspect; Split mixed reuses stackedGeo (swap for BACK_WIDE). PREVIEW-ONLY; recording format
   unchanged. Cycle pill in BottomControls (onCycleAspect).
10. **P10 1080p60**: CapabilityProbe probes ALL sizes (was take(12)); streamFpsCaps anySizeFps across qualifying sizes
    (was largest-only false denial). AE FPS lock + FormatSelection honest fallback already present.
- Constraints: no new deps/streams; PR#2 open (no merge/release). NO device/emulator: ALL hardware claims [needs device];
  P3 before/after is schematic. TextureView mini latency + level remap sign need device confirm. commits 5cb5de8,
  9652eb7, 19ec546, +docs. 149 tests (+GuideMap/StartSync/LevelMath/PipMath/FrontBackAspect, -ZoomTrackerRect).

## Iteration 16 — 4K opening + guide-map rebuild + true rounded clipping (2026-12-02), PR#2 open, 153 local tests
1. **P1 4K opening RE-INVESTIGATED (Iter-15 PTS hypothesis NOT trusted)**: real cause = 4K first-keyframe
   warmup fills encoder input BufferQueue -> eglSwapBuffers BLOCKS GL thread -> updateTexImage latches latest,
   intermediate camera frames DROPPED -> opening genuinely lost; Iter-15 PtsAnchor relabels late start to 0 +
   trims audio lead = HIDES the loss. Fix: VideoEncoder low-latency keys (KEY_PRIORITY=0, KEY_LATENCY=1,
   KEY_MAX_B_FRAMES=0, KEY_LOW_LATENCY=1 API30+ runCatching) + RenderThread.scheduleDraw coalescing (AtomicBoolean,
   one pending draw consumes latest; no-op at 1080p). PtsAnchor kept as ~0-shift safety net but origin shift +
   audioLeadDrops LOGGED. Diagnostics TwinTakeRec: REC start config/startNs, first video frame delayMs, first90
   intervals min/max/avg/irregular, GL sensor-gap drop counts, encoder first out sinceDrainMs, audio start/first
   pts, REC stop durationMs/videoFrames/expected~/glConsumed/glDropped. STILL [needs device]; not claimed fixed.
2. **P2 guide map REBUILT as dedicated floating GL window** (rejected 3x: Iter13 centered box, Iter14 fake gyro,
   Iter15 correct math but faint/grid/in-main inset). New previewC WindowSurface + RenderThread.drawGuideMap +
   CameraScreen.GuideMapWindow (3rd TextureView). Wide overview genuine (hw=min, digital on same texture); window
   sized to upright full-feed aspect (guideMapAspect from sensor+effective rotation) so cover-fit no-op = whole
   scene. Yellow rect from GuideMap.effectiveCrop (same sampler chain incl pan), bold 1.0/0.92/0.10 + dark outline,
   12% visibility floor, small center marker, NO grid. Removed in-main drawTracker + ZoomTrackerFrame overlay.
3. **P2 tap-to-recenter**: tapGuideMap(fx,fy) -> pan=(fx-0.5,0.5-fy) upright (linear because map aspect==full
   aspect), clamped GuideMap.maxPan(zoom)=0.5-0.5/zoom-0.10 (crop edge never passes guarded 0.9 edge -> no black).
   animatePan smoothstep 12 steps. Pan applied in drawCoverClip via shaderRot rotation added to EIS warp -> WYSIWYG
   (preview+encoders). Only while trackerOn; auto-resets on zoom-out/camera switch. dragGuide/toggleGuideExpanded/
   resetGuide; default upper-left clear of PiP middle-right + zoom bar. RenderParams.panX/panY/fps added.
4. **P3 black corners ROOT CAUSE**: mini TextureView clipToOutline over OPAQUE-black GL clear (0,0,0,1) -> clipped
   corners = opaque black wedges; main SurfaceView is BELOW window so corners must be alpha-0 to reveal it. Fix:
   FrameProgram rounded SDF rewritten WINDOW-SPACE (gl_FragCoord + uResolution + uRadius px -> circular any aspect,
   independent of cover viewport overflow); floating windows (previewB mini, previewC map) clear TRANSPARENT (0,0,0,0)
   + rounded=true -> discarded corners alpha-0 -> reveal main SurfaceView. Removed clipToOutline from mini;
   drawSolid resets uRounded=0 (rect not SDF-clipped). setOverlayRadii(miniPx,mapPx) keeps GL radius == Compose border.
   Split panels square (radius 0, opaque). drawFront also supports rounded (front mini).
5. **P4 interface**: map upper-left, no grid/blur/glass, never covers zoom bar/Record, separate from Front/Back PiP
   (hidden when frontBack). Main stays SurfaceView (low latency); only mini+map TextureViews. Map drawn only >=15x
   Single Lens (GPU saved); no per-frame allocations; no new stream/session restart.
- Constraints: no new deps/streams; PR#2 open (no merge/release). NO device: ALL hardware claims [needs device];
  P1 before/after SCHEMATIC; green CI (153) is NOT acceptance. commits 7e8127d +docs. CI 46893824266 SUCCESS
  (assembleDebug+testDebugUnitTest pipefail, compile-errors step skipped). 153 tests (+4 GuideMap pan-clamp).
  Device checklist in TESTING.md "Iteration 16" is mandatory for completion.

## Iteration 17 — liquid glass + arc zoom + Samsung map + Photographic Styles (2026-12-02), PR#2 open, 168 local tests
1. **4K continued**: timing path re-verified correct (sensor-ts PTS, EGL presentation time, FPS lock,
   TEMPLATE_RECORD). Remaining risk = encoder warm-up/throughput drops. Added KEY_OPERATING_RATE + immediate
   PARAMETER_KEY_REQUEST_SYNC_FRAME (first IDR prompt) on top of Iter16 low-latency+coalescing+diagnostics.
   STILL [needs device]; NOT claimed fixed. Acceptance = TwinTakeRec log set (first-frame delay ~1 period,
   glDropped~0, videoFrames~expected).
2. **Photographic Styles**: domain PhotographicStyle (presets standard/amber/glow/vibrant/rich/cool/rose/mono;
   StyleGrade warmth/tint/sat/contrast/bright in [-1,1]; resolve=preset+padDelta+undertoneDelta clamped).
   GL FrameProgram setGrade (5 uniforms) applied to ALL texture draws (preview+encoders, WYSIWYG), never solid
   overlays; neutral=no-op. StylesSheet = 2D dot pad (x warmth,y tone) + undertone slider + preset chips, glass.
   TopBar palette button toggles. VM style setters; RenderParams.style.
3. **Arc zoom ruler**: ArcZoomMath (log zoom<->t, concave-up arcY center lowest, ticks/labelU) + ArcZoomSlider
   (Canvas tick arc + red indicator rides arc, horizontal drag scrubs right=in). ZoomBar = glass zoom-value pill
   + ArcZoomSlider(presets=empty) + glass preset row. Replaced auto-hide DialSlider in ZoomBar (DialSlider still
   used by ManualDrawer).
4. **Samsung zoom map restyle**: drawGuideMap now WHITE framing rect + thin white quadrant cross grid + small
   white center dot (was yellow). GuideMapWindow adds hand (PanTool) drag icon top-left + expand top-right.
   Real-crop math + tap/drag/expand unchanged from Iter16.
5. **Liquid glass**: ui/components/LiquidGlass.kt (Modifier.liquidGlass = shadow+clip+translucent dark base+
   vertical white gradient+rim border; GlassPanel; GlassIconButton circular). Applied to zoom pill, ManualDrawer,
   StylesSheet. NO true backdrop blur (cross-API) — gradient+rim reads as glass.
6. **Icon language**: Overlays.ViewfinderCorners (4 thin L brackets) on slot A; badge glass pills; GlassIconButton.
- Constraints: PR#2 open (no merge/release). NO device: ALL visual/4K claims [needs device]; green CI(168) NOT
  acceptance. commit e778c3d +docs. CI 46900464007 SUCCESS. +PhotographicStyleTest(8)+ArcZoomMathTest(7).

## Iteration 18 — 4K FBO fast-path + compact UI + moving zoom ring (2026-12-02), PR#2 open, 168 local tests
1. **4K fast-path**: gl/FrameTarget.kt (FBO, never-throws, isValid gate) + Shaders.BlitProgram (sampler2D).
   RenderThread renders graded/zoomed upright back crop ONCE to FBO (renderBackToFbo) then blitCover to BOTH
   encoders (halves expensive 4K OES sampling+sharpen/grade). Previews stay DIRECT (proven) so live view never
   breaks; FBO unavailable -> fallback direct. Previews drawn BEFORE encoders (Record never stalls preview).
   ensureFbo creates/resizes FBO at upright dims only on change. STILL [needs device]; if drops persist next
   step = dedicated encoder thread w/ shared EGL context (full decouple). FBO orientation must be checked in
   RECORDING vs preview on device.
2. **Moving zoom ring**: ArcZoomSlider inverted — tick RING scrolls (x = w/2 + (tt - t)*ppT, ppT=w*1.5) under
   FIXED centre red indicator; drag moves ring with finger (drag left = zoom in, nt = t - drag/ppT); haptic
   (TextHandleMove) when round(t*24) major crosses centre (LaunchedEffect). ArcZoomMath unchanged.
3. **Compact top status**: TopBar big RES/FPS HudPill -> StatusBadge glass badges (res accent + fps) + caret,
   tap opens format drawer. Frees top-bar space (icon-indicator style per reference).
4. **Compact Styles**: StylesSheet pad 180->120dp, slider 22dp, preset strip small, header = preset name + tiny
   close; CameraScreen bottom 150->118dp. No longer covers viewfinder.
- Constraints: PR#2 open. NO device: 4K/FBO/ring/compact all [needs device]; green CI(168) NOT acceptance.
  commit cfc3f67 +docs. CI 46907214772 SUCCESS. No new domain tests (GL/UI only).

## Iteration 19 — hidden Settings fix + full-app glass polish (2026-12-02), PR#2 open, 168 local tests
1. **Settings hidden root cause**: top bar right cluster = six 48dp HudIconButton + left badges overflowed
   typical width -> last icon (Settings) clipped. Fix: HudIconButton 48->40dp (icon 20dp); TopBar badges
   tighter (gap 4, removed caret, padding 4). Net ~330-340dp fits >=360dp. If <360dp still tight -> responsive
   icon size / overflow menu next.
2. **Glass polish**: liquidGlass applied to HudPill, Banner, FormatDrawer, LensModeToggle, aspect pill,
   RecordingStatus (were flat CameraSurface). CameraScreen adds top(110dp)/bottom(230dp) black gradient scrims
   behind HUD for legibility (non-interactive, above preview below bars).
- Constraints: PR#2 open. NO device: top-bar fit/scrim/glass [needs device]; green CI(168) NOT acceptance.
  commit f83dc16 +docs. CI 46914205538 SUCCESS. UI-only, no new domain tests. Review/Settings screens unchanged.

## Iteration 20 — squeezed/soft recordings debugged + fixed (2026-12-02), PR#2 open, 169 local tests
1. **SQUEEZE root cause**: drawFront (Front/Back 2nd file) used coverUvScale (UV-scale crop) = the mechanism
   recorded as failing on device. Converted drawFront to the SAME proven viewport-clip cover as drawCoverClip
   (virtual viewport = front upright aspect, GL clips overflow -> true center crop, never stretched). Single-
   lens front AND back already route through drawCoverClip (proven) -> unchanged. coverUvScale still used ONLY
   by drawGuideMap overview (preview-only, fine).
2. **SOFT root causes**: (a) Iter18 FBO = sensor->FBO->encoder DOUBLE resample. REMOVED entirely (deleted
   FrameTarget.kt + BlitProgram, removed ensureFbo/renderBackToFbo/blitCover/uprightDims + fields + release).
   Encoders now sample camera texture ONCE directly (drawCoverClip). (b) sharpenStrength=0 below 10x zoom ->
   GL feed unsharpened at 1x while ISP preview is sharpened. Added ZoomModel.outputSharpen = 0.15 floor +
   0.85*sharpenStrength (WYSIWYG). ViewModel sharpen=outputSharpen(displayZoom). +1 test (169).
3. **Diagnostic**: one-shot ENC geom log (encGeomLogged flag) at first encoded frame: stream dims, rotP/rotOff,
   aspectRot, fullAspect, portrait/landscape encoder px, frontReady. For honest device aspect/res confirmation.
4. **TRADEOFF (honest)**: reverting FBO prioritizes quality over unverified 4K throughput. Kept previews-first +
   encoder low-latency keys. If 4K drops return on device -> dedicated shared-context encoder thread NEXT (not
   FBO). Back landscape 16:9 from upright 4:3 sensor is inherently width-limited (architectural, not squeeze).
   Concurrent front stays 720p (bandwidth-safe); single-lens front uses full primary stream.
- Constraints: PR#2 open. NO device: all [needs device]; green CI(169) NOT acceptance. commit c28b994 +docs.
  CI 46919002448 SUCCESS. Net -202/+61 lines (FBO removal simplification).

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
   **[Iter15] The GL clock advances only when an encoder window is valid; the Muxer re-anchors the
   origin to the FIRST WRITTEN video sample (PtsAnchor) and shifts video+audio by that constant
   (never stretch). Keep `domain/StartSync.kt` pure + tested; do not discard real motion to hide startup.**
   **[Iter16] The PTS anchor is a sync safety-net, NOT a fix for lost opening frames. The real 4K cause
   is encoder warm-up backpressure dropping frames; reduce it (low-latency keys + GL coalescing) and
   REPORT genuine drops (first-frame delayMs, glDropped, audioLeadDrops, duration vs expected). Never
   claim 4K fixed without device logs showing a prompt first frame + ~0 drops.**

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
