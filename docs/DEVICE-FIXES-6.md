# TwinTake — Device bug batch 6 (launch crash at camera preview + OpenGL init)

**Symptom:** the latest build crashed back to the home screen ~1 second after launch, right as the
camera preview and OpenGL renderer were coming up.

**Root cause (working diagnosis):** two unguarded paths on the GL thread, both triggered when the
Compose `SurfaceView`s settle/recreate about a second into launch:

1. `WindowSurface`/`EglCore` used `check(...)` and **threw `IllegalStateException`** when an EGL window
   could not be created or made current on a Surface that Compose had just destroyed/resized. Window
   creation in `RenderThread.setPreviewSurfaces` / `setEncoderSurfaces` / pending-init ran **outside any
   try/catch on the GL thread**, so the exception was uncaught → process death.
2. The last preview window was left **current between frames**. When that window was destroyed,
   `SurfaceTexture.updateTexImage()` ran with a destroyed current drawable → **native crash** on some
   GPU drivers.

Both are now guarded. The fix also hardens Camera2, the gyro, permissions, and adds an on-device crash
catcher so any future crash is recoverable and readable without ADB. Device retest is still required —
there is no emulator/device in this environment, so CI is the compile/test authority.

CI run **46827430050** (commit `b7239ea`): see the run page for the green build + `TwinTake-debug-apk`
artifact. **86/86 unit tests** pass; the full Compose + Camera2 + GL + MediaCodec app compiles.

---

## Area 1 — GL/EGL threading & shared surfaces (the actual crash)

**Contract:** all GLES/EGL/SurfaceTexture work happens on the single dedicated `TwinTake-GL` thread
with an active EGLContext — never the Main UI thread or the Camera2 background thread. One EGLContext,
one camera-input `SurfaceTexture` per camera, rendered **sequentially** to each active output's
EGLSurface on that thread.

- **`gl/WindowSurface.kt` — never throws.**
  - Constructor: if `!surface.isValid`, the EGL window is `EGL_NO_SURFACE` (no exception).
  - `isValid` = EGL window alive **and** `surface.isValid`.
  - `makeCurrent(): Boolean` — checks `isValid`, calls `eglMakeCurrent`, re-queries the EGL width/height,
    and returns `false` unless both are `> 0`. A destroyed/resized surface yields `false`, never a throw.
  - `swap(pts): Boolean` — guarded by `isValid` and wrapped in try/catch.
  - `release()` — `runCatching`, idempotent.
- **`gl/EglCore.kt` — non-throwing window API.**
  - `createWindowSurface(surface)` returns `EGL_NO_SURFACE` on failure (no `check`).
  - `makeCurrent(surface): Boolean` returns the raw `eglMakeCurrent` result (no `check`).
  - `makePbufferCurrent()` restores the 1×1 pbuffer as the current drawable.
  - (The pbuffer init keeps a `check` — but it runs inside `RenderThread.start()`'s try/catch, so a
    fundamental EGL failure reports `onError("GL init failed")` instead of crashing.)
- **`gl/RenderThread.kt`.**
  - `safeWindow(surface)` creates an EGL window **only** for a live Surface + context, wrapped in
    `runCatching` (returns `null` otherwise). Used by `setPreviewSurfaces`, `setEncoderSurfaces`, and the
    pending-init in `start()` — every window-creation site.
  - `drawBack`/`drawFront` begin with `if (!win.makeCurrent()) return` — a destroyed/resized surface
    skips that frame instead of crashing. `surface.isValid` + `EGL_NO_SURFACE` are checked before every
    draw (inside `makeCurrent`).
  - `drawFrame` makes the **pbuffer current before `updateTexImage()`** (back **and** front), wraps each
    `updateTexImage()` in `runCatching`, and restores the pbuffer in a `finally` — so a destroyed preview
    window is **never current** during `updateTexImage()`/`getTransformMatrix()`/`eglSwapBuffers()`.
  - Resize / PiP↔Split toggle: `setPreviewSurfaces` releases the old window and recreates via `safeWindow`
    only when the bound `Surface` identity genuinely changes (the persistent `PreviewStage` keeps stable
    surfaces, so most toggles never recreate at all). `makeCurrent` re-queries the EGL size each frame.

## Area 2 — Camera2 stabilization / FPS guards

- **`CameraEngine.open()`** — the whole synchronized body is wrapped in try/catch → `onError("Couldn't
  start the camera…")` + `needsReopen = true`. A GL-init failure (`awaitInputSurface`) or camera-access
  error can no longer crash the camera thread. `createCaptureSession`/`setRepeatingRequest` were already
  try-wrapped with a safe fallback.
- **`lockFps()`** — early-returns when `aeFpsRanges` is empty (we couldn't read the advertised list), and
  the `set(CONTROL_AE_TARGET_FPS_RANGE, …)` is wrapped in `runCatching`. `bestFpsRange` only ever returns
  a member of the advertised list — **no hardcoded FPS is forced**.
- **`applyStabilization()`** — every key is set **only to a value the lens advertises**, inside try/catch
  (an odd HAL falls back to the template defaults):
  - `canEis = hasVideoEis || hasPreviewStabilization` (from `CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES`),
    `hasOis` from `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`.
  - **OFF:** sets `VIDEO_STABILIZATION_MODE_OFF` only if `canEis`, `OPTICAL_STABILIZATION_MODE_OFF` only
    if `hasOis`.
  - **ON:** API 33+ `PREVIEW_STABILIZATION` → classic `VIDEO_ON` (+ `OIS_ON` only if `hasOis`) → `OIS_ON`
    alone. Unsupported keys are never written.

## Area 3 — Gyro & permissions

- **`GyroStabilizer`** — `getDefaultSensor(TYPE_GYROSCOPE)` / `TYPE_ROTATION_VECTOR` are null-checked
  (`?.let` only registers a non-null sensor). High-rate (`SENSOR_DELAY_FASTEST`) events are now delivered
  on a **dedicated `TwinTake-Gyro` HandlerThread**, not the main UI thread. The published `warp` is
  `@Volatile`, so the GL/render ticker reads it safely across threads. `stop()` quits the sensor thread.
- **Permissions** — `CameraEngine.open()` checks `CAMERA` before `openCamera()` (avoids
  `SecurityException`); `CameraViewModel.openCamera()` hard-gates on **both `CAMERA` and `RECORD_AUDIO`**
  before opening the camera or starting the gyro. The camera UI itself only composes once both are
  granted (`MainActivity`). The GL `render.start()` is a permission-free 1×1 **pbuffer warm-up** wrapped
  in try/catch — it touches no camera/mic and cannot throw uncaught.

## Area 4 — On-device crash catcher

- **`TwinTakeApp.onCreate()`** installs `Thread.setDefaultUncaughtExceptionHandler` **first**, saving the
  full stack trace (plus timestamp, thread name, Android version, device model) to
  `filesDir/last_crash.txt`, then delegates to the previous (system) handler so the process exits
  normally. The handler itself never throws. `probeCapabilities()` is also wrapped so a capability-read
  failure can't crash startup.
- **`MainActivity`** — on next launch, if `last_crash.txt` exists, a scrollable monospace `AlertDialog`
  shows the trace with a **Copy** button (and Dismiss). Camera init is **held until the dialog is
  dismissed** (the file is deleted on dismiss), so the app can't re-crash before the user reads/copies
  the report. This makes on-device debugging possible without ADB.

### Follow-up (commit `32962fa`) — the catcher's first catch: gyro `SecurityException`

The crash dialog surfaced a `SecurityException` from `GyroStabilizer.start()` (the
`sensorManager.registerListener(..., SENSOR_DELAY_FASTEST, ...)` call): on **API 31+**, sampling sensors
faster than 200 Hz requires the **`HIGH_SAMPLING_RATE_SENSORS`** permission, and it wasn't declared. The
exception escaped `gyro.start()` → `openCamera()` on the main thread. Fixed two ways:

1. **Manifest** now declares `android.permission.HIGH_SAMPLING_RATE_SENSORS` — a *normal* (install-time)
   permission: no runtime prompt, ignored on API < 31.
2. **`GyroStabilizer.registerSafe()`** — each registration tries `SENSOR_DELAY_FASTEST`, and on
   `SecurityException` falls back to **`SENSOR_DELAY_GAME` (~50 Hz)**, which needs no special permission
   and is ample for EIS (the rate-independent `alphaForDt` smoothing adapts to the lower sample rate
   automatically). The fallback itself is `runCatching`-wrapped, so `start()` can **never** throw into
   `openCamera()` — worst case a sensor is skipped and EIS degrades gracefully.

---

## Tests & verification

- **86/86** domain unit tests pass (no regression — the crash fix is in the Android/GL layer, which the
  JVM domain tests don't exercise; CI compiles the full app).
- Local framework harness compiles `domain/camera/gl/record` cleanly (exit 0). `ui/` + the root package
  (`MainActivity`, `TwinTakeApp`) are compiled by CI.
- **Device retest required** (no device/emulator here). Suggested checklist:
  1. Cold launch → preview appears and **stays up** past the 1-second mark (no home-screen crash).
  2. Toggle PiP ↔ Split repeatedly and rotate/resize → no crash, no black frames.
  3. Start/stop recording in each layout → no crash; both files save.
  4. If a crash ever recurs: relaunch → the **crash dialog** shows the trace; **Copy** works; Dismiss
     resumes the camera.

## Limits / notes

- The crash fix is defensive: where a surface or HAL misbehaves, the frame is **skipped** or the camera
  reports a plain-language error rather than crashing. This trades a rare dropped frame for stability.
- Root cause is a working diagnosis from the reported timing + code audit; the exact device/GPU that
  triggered the native `updateTexImage` crash isn't reproducible here. The crash catcher will capture the
  precise trace if any path remains.
- Gyro EIS smoothing, horizon ±15°, hardware-EIS-at-4K60, and Front/Back HD≤30 limits from batch 5 are
  unchanged.