package com.twintake.camera.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Size
import android.view.Surface
import com.twintake.camera.domain.FocusMapping
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.ManualMapping
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.WhiteBalance
import com.twintake.camera.gl.RenderThread
import java.util.concurrent.Executor

/**
 * Camera2 controller. Single-lens mode opens one device (front or back); Front/Back mode opens a
 * concurrent pair, each with its own session feeding its own GL texture. All manual parameters,
 * zoom, stabilization, torch and focus are applied through a persisted repeating-request builder.
 */
class CameraEngine(
    context: Context,
    private val caps: DeviceCapabilities,
    private val render: RenderThread,
) {
    private val appContext = context.applicationContext
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val executor = Executor { handler.post(it) }

    private var backDevice: CameraDevice? = null
    private var frontDevice: CameraDevice? = null
    private var backSession: CameraCaptureSession? = null
    private var frontSession: CameraCaptureSession? = null
    private var backBuilder: CaptureRequest.Builder? = null
    private var frontBuilder: CaptureRequest.Builder? = null
    private var backSurface: Surface? = null
    private var frontSurface: Surface? = null

    private var lens: LensCapabilities? = null
    private var streamSize: Size = Size(1920, 1080)
    private var fps = 30
    private var stabilization = true
    private var manual = ManualState()
    private var hardwareZoom = 1f
    private var torch = false
    private var aeAfLock = false
    // PHOTO mode: extra still-capture outputs added to the primary session. Video mode keeps the
    // session GL-only (unchanged), so the recording path is never affected by photo support.
    private var photoMode = false
    private var photoSurfaces: List<Surface> = emptyList()
    private var lastResult: CaptureResult? = null
    private var opened = false
    private val lock = Any()
    @Volatile private var isClosing = false
    @Volatile private var manualPending = false
    @Volatile private var zoomPending = false
    // Set when the device drops (disconnect/error) so the ViewModel re-opens on next resume.
    @Volatile var needsReopen = false
        private set

    var onError: ((String) -> Unit)? = null
    var onOpened: (() -> Unit)? = null

    /** True when the primary session is configured and not being torn down. */
    val isSessionActive: Boolean get() = synchronized(lock) { backSession != null && !isClosing }

    fun start() {
        thread = HandlerThread("TwinTake-Camera").apply { start() }
        handler = Handler(thread.looper)
    }

    @SuppressLint("MissingPermission")
    fun open(lensMode: LensMode, facingFront: Boolean, streamSize: Size, fps: Int, stabilization: Boolean) {
        if (!::handler.isInitialized) return
        // Never call openCamera without the runtime permission (avoids a SecurityException crash).
        if (appContext.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onError?.invoke("Camera permission needed")
            return
        }
        // Serialize open/close on the camera thread so a resume can never race a pause.
        handler.post {
            synchronized(lock) {
                try {
                    closeInternalLocked()
                    isClosing = false
                    needsReopen = false
                    this.streamSize = streamSize
                    this.fps = fps
                    this.stabilization = stabilization
                    val primary = if (facingFront) caps.front else caps.back
                    if (primary == null) { onError?.invoke("No camera available"); return@synchronized }
                    lens = primary
                    render.setBufferSize(streamSize.width, streamSize.height)
                    backSurface = render.awaitInputSurface()
                    if (lensMode == LensMode.FRONT_BACK && caps.hasConcurrent && Build.VERSION.SDK_INT >= 30) {
                        frontSurface = render.frontInputSurface()
                        openDevice(caps.back!!.id, isFront = false)
                        openDevice(caps.front!!.id, isFront = true)
                    } else {
                        // Single-lens (front OR back): the PRIMARY camera always feeds the main GL texture
                        // (backSurface/backTex) and the back session. Routing a single front camera through
                        // isFront=true left frontSurface null -> no session -> frozen preview (the "mirror/
                        // flip freezes" bug). Mirroring/rotation for front is handled in the render params.
                        openDevice(primary.id, isFront = false)
                    }
                } catch (e: Exception) {
                    // GL init failure / camera access error must never crash the camera thread.
                    onError?.invoke("Couldn't start the camera: ${e.message}")
                    needsReopen = true
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openDevice(id: String, isFront: Boolean) {
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (isClosing) { camera.close(); return }
                    if (isFront) { frontDevice = camera; frontSurface?.let { createSession(camera, it, front = true) } }
                    else { backDevice = camera; backSurface?.let { createSession(camera, it, front = false) } }
                }
                override fun onDisconnected(camera: CameraDevice) {
                    // Clean release; flag for re-init when the app regains focus. No scary error spam.
                    handler.post { synchronized(lock) { releaseDeviceLocked(camera, isFront) } }
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    handler.post { synchronized(lock) { releaseDeviceLocked(camera, isFront) } }
                }
            }, handler)
        } catch (e: SecurityException) {
            onError?.invoke("Camera permission needed")
        } catch (e: CameraAccessException) {
            needsReopen = true
        } catch (e: Exception) {
            onError?.invoke("Couldn't open camera: ${e.message}")
        }
    }

    /** Tear down one device after disconnect/error and arm a reopen on next resume. */
    private fun releaseDeviceLocked(camera: CameraDevice, isFront: Boolean) {
        runCatching { camera.close() }
        if (isFront) {
            runCatching { frontSession?.close() }; frontSession = null; frontBuilder = null; frontDevice = null
        } else {
            runCatching { backSession?.close() }; backSession = null; backBuilder = null; backDevice = null
            opened = false
        }
        needsReopen = true
    }

    private fun createSession(camera: CameraDevice, surface: Surface, front: Boolean) {
        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(surface) }
            // Stabilization is a session parameter on many HALs; set it before configuration so the
            // first frames are already stabilized (no reconfigure glitch at 4K60).
            val stabLens = if (front) caps.front else (lens ?: caps.back)
            stabLens?.let { applyStabilization(builder, it) }
            val output = OutputConfiguration(surface)
            val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(output), executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        synchronized(lock) {
                            if (isClosing) { runCatching { session.close() }; return }
                            if (front) { frontSession = session; frontBuilder = builder; applyFrontDefaults(builder) }
                            else { backSession = session; backBuilder = builder; applyBackDefaults(builder) }
                            repeat(front)
                            if (!front && !opened) { opened = true; onOpened?.invoke() }
                            if (front && backSession != null && !opened) { opened = true; onOpened?.invoke() }
                        }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        runCatching { session.close() }
                        if (!isClosing) onError?.invoke("Couldn't configure the camera session")
                    }
                })
            runCatching { config.setSessionParameters(builder.build()) }
            camera.createCaptureSession(config)
        } catch (e: Exception) {
            onError?.invoke("Session failed: ${e.message}")
        }
    }

    private fun applyBackDefaults(builder: CaptureRequest.Builder) {
        val l = lens ?: return
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        lockFps(builder, l)
        applyStabilization(builder, l)
        applyZoom(builder, l)
        applyManual(builder, l)
        applyTorch(builder, l)
    }

    private fun applyFrontDefaults(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        caps.front?.let { lockFps(builder, it); applyStabilization(builder, it) }
    }

    /**
     * Lock CONTROL_AE_TARGET_FPS_RANGE to the exact selected frame rate when the device offers a
     * fixed [fps, fps] range (else the tightest range that still reaches fps). A fixed range stops
     * auto-exposure from lengthening frames and dropping FPS mid-recording in low light.
     */
    private fun lockFps(builder: CaptureRequest.Builder, l: LensCapabilities) {
        // Never force a range the device doesn't advertise. bestFpsRange only returns a member of
        // aeFpsRanges when it's non-empty; if we couldn't read the list, leave the template default.
        if (l.aeFpsRanges.isEmpty()) return
        val r = l.bestFpsRange(fps)
        runCatching { builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(r.first, r.second)) }
    }

    private fun applyStabilization(builder: CaptureRequest.Builder, l: LensCapabilities) {
        // Every key is set ONLY to a value the lens advertises (hasVideoEis / hasPreviewStabilization
        // come from CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES; hasOis from
        // LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION). Wrapped so an odd HAL can never crash us.
        try {
            val canEis = l.hasVideoEis || l.hasPreviewStabilization
            if (!stabilization) {
                if (canEis) builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                if (l.hasOis) builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                return
            }
            // Prefer PREVIEW_STABILIZATION (API 33+): warps the GL-fed stream (viewfinder + recording)
            // and lets the HAL combine hardware + software stabilization. Else classic ON (+OIS when
            // supported), else OIS alone. Where the HAL can't stabilize 4K60 it reports OFF and the
            // gyro EIS crop keeps footage steady.
            when {
                l.hasPreviewStabilization && Build.VERSION.SDK_INT >= 33 -> {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
                }
                l.hasVideoEis -> {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                    if (l.hasOis) builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
                }
                l.hasOis -> {
                    if (canEis) builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                    builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
                }
            }
        } catch (e: Exception) {
            // Unsupported key on this device -> leave the template defaults; never crash.
        }
    }

    private fun applyZoom(builder: CaptureRequest.Builder, l: LensCapabilities) {
        if (l.hasZoomRatio && Build.VERSION.SDK_INT >= 30) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, hardwareZoom.coerceIn(l.zoomMin, l.zoomMax))
        } else {
            val active = l.sensorPixelSize
            val zoom = hardwareZoom.coerceAtLeast(1f)
            val cw = (active.width / zoom).toInt().coerceAtLeast(1)
            val ch = (active.height / zoom).toInt().coerceAtLeast(1)
            val left = (active.width - cw) / 2
            val top = (active.height - ch) / 2
            builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cw, top + ch))
        }
    }

    /** Full-sensor (zoom = 1) capture for the enhancement burst — real subpixel detail for super-resolution. */
    private fun applyFullSensorZoom(builder: CaptureRequest.Builder, l: LensCapabilities) {
        if (l.hasZoomRatio && Build.VERSION.SDK_INT >= 30) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, 1f.coerceIn(l.zoomMin, l.zoomMax))
        } else {
            val active = l.sensorPixelSize
            builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(0, 0, active.width, active.height))
        }
    }

    private fun applyManual(builder: CaptureRequest.Builder, l: LensCapabilities) {
        // White balance (Temp/Tint).
        if (manual.isManualWb && l.hasManualPostProcessing) {
            val g = WhiteBalance.gains(manual.tempK, manual.tint)
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, android.hardware.camera2.params.RggbChannelVector(g.r, g.g1, g.g2, g.b))
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        // Exposure.
        if (manual.isManualExposure && l.hasManualSensor) {
            val iso = manual.iso ?: (lastResult?.get(CaptureResult.SENSOR_SENSITIVITY) ?: 400)
            val baseShutter = manual.shutterNs ?: (lastResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 16_666_667L)
            val shutter = ManualMapping.applyEvToShutter(baseShutter, manual.ev, l.exposureRangeNs.first, l.exposureRangeNs.last)
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, ManualMapping.clampIso(iso, l.isoRange.first, l.isoRange.last))
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, ManualMapping.capShutterToFramePeriod(shutter, fps))
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, 0)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            val step = l.aeCompStep
            val steps = ManualMapping.evToCompensation(manual.ev, (step * 100).toInt(), 100, l.aeCompRange.first, l.aeCompRange.last)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, steps)
        }
        builder.set(CaptureRequest.CONTROL_AE_LOCK, aeAfLock)

        // Focus: manual focus distance (diopters) when the lens supports it and the user opted in;
        // otherwise continuous-video AF. Switching AF<->MF only rebuilds the repeating request — it
        // never restarts the session, so the preview never freezes.
        if (manual.focusMf && l.hasManualFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, FocusMapping.diopters(manual.focusProgress, l.minFocusDistance))
        } else if (!aeAfLock) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
    }

    private fun applyTorch(builder: CaptureRequest.Builder, l: LensCapabilities) {
        if (l.hasFlash) {
            builder.set(CaptureRequest.FLASH_MODE,
                if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        }
    }

    private fun repeat(front: Boolean) {
        // Guard every repeating-request update (zoom / manual / focus) against a closing/closed
        // session so teardown never throws "Session has been closed; further changes are illegal".
        if (isClosing) return
        synchronized(lock) {
            if (isClosing) return
            try {
                if (front) {
                    val s = frontSession ?: return
                    val b = frontBuilder ?: return
                    s.setRepeatingRequest(b.build(), null, handler)
                } else {
                    val s = backSession ?: return
                    val b = backBuilder ?: return
                    s.setRepeatingRequest(b.build(), captureCallback, handler)
                }
            } catch (e: IllegalStateException) {
                // Session already closed (pause/disconnect) — expected, not an error to surface.
                needsReopen = true
            } catch (e: CameraAccessException) {
                needsReopen = true
            } catch (e: Exception) {
                onError?.invoke("Capture failed: ${e.message}")
            }
        }
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            lastResult = result
        }
    }

    // ---- Public controls (called from the ViewModel; hop to the camera thread) ----

    /**
     * Coalesce rapid zoom updates (P3): while one apply is queued, later calls just refresh
     * [hardwareZoom] and the queued apply picks up the latest value. This stops a fast drag/pinch from
     * flooding setRepeatingRequest at 60 Hz (the primary zoom-jitter source). The ViewModel additionally
     * rate-limits how often it calls this. The last valid crop region is preserved between applies.
     */
    fun setHardwareZoom(ratio: Float) {
        hardwareZoom = ratio
        if (zoomPending) return
        zoomPending = true
        handler.post {
            zoomPending = false
            lens?.let { l -> backBuilder?.let { applyZoom(it, l); repeat(false) } }
            // P3 measurement: count coalesced hardware-crop requests and log the rate once per second so
            // on-device verification can confirm updates are ~30/s (not one per pointer event).
            zoomApplyCount++
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - zoomRateWindowStart >= 1000L) {
                android.util.Log.i("TwinTakeZoom", "hardware zoom applies/s=$zoomApplyCount (coalesced)")
                zoomApplyCount = 0
                zoomRateWindowStart = now
            }
        }
    }

    /** Coalesced hardware-crop applies in the current 1s window (P3 request-rate measurement). */
    @Volatile private var zoomApplyCount = 0
    @Volatile private var zoomRateWindowStart = 0L

    /** The active lens's Camera2 characteristics (for DngCreator / diagnostics); null if not open. */
    fun currentCharacteristics(): CameraCharacteristics? {
        val l = lens ?: return null
        return runCatching { manager.getCameraCharacteristics(l.id) }.getOrNull()
    }

    fun setManual(state: ManualState) {
        manual = state
        // Coalesce rapid slider updates: while one apply is queued, later calls just refresh `manual`
        // and the queued apply picks up the latest value. Avoids flooding setRepeatingRequest (which
        // can destabilize the preview) during a drag, while still applying the final value promptly.
        if (manualPending) return
        manualPending = true
        handler.post {
            manualPending = false
            lens?.let { l -> backBuilder?.let { applyManual(it, l); repeat(false) } }
        }
    }

    fun setTorch(on: Boolean) {
        torch = on
        handler.post { lens?.let { l -> backBuilder?.let { applyTorch(it, l); repeat(false) } } }
    }

    fun setAeAfLock(locked: Boolean) {
        aeAfLock = locked
        handler.post {
            lens?.let { l ->
                backBuilder?.let { b ->
                    applyManual(b, l)
                    if (locked) {
                        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                        lastResult?.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let {
                            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, it)
                        }
                    } else {
                        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    }
                    repeat(false)
                }
            }
        }
    }

    /**
     * Tap-to-focus at normalized SENSOR coordinates (0..1). Sends a ONE-SHOT AF trigger via capture(),
     * then returns the repeating request to IDLE. Previously AF_TRIGGER_START was left in the repeating
     * request, re-triggering AF every frame (constant hunting, poor close-focus). Also skips re-triggering
     * while a scan is already active, and respects CONTROL_MAX_REGIONS_AF.
     */
    fun tapFocus(nx: Float, ny: Float) {
        handler.post {
            val l = lens ?: return@post
            val b = backBuilder ?: return@post
            val s = backSession ?: return@post
            if (isClosing) return@post
            // Don't stack triggers on an in-flight scan (reduces hunting / focus pumping).
            val afState = lastResult?.get(CaptureResult.CONTROL_AF_STATE)
            if (afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN) return@post
            val active = l.sensorPixelSize
            if (l.maxRegionsAf > 0) {
                val size = (active.width * 0.1f).toInt().coerceAtLeast(1)
                val cx = (nx * active.width).toInt().coerceIn(0, active.width - size)
                val cy = (ny * active.height).toInt().coerceIn(0, active.height - size)
                val region = MeteringRectangle(cx, cy, size, size, MeteringRectangle.METERING_WEIGHT_MAX)
                b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            }
            // One-shot trigger, then IDLE in the repeating request so AF settles instead of re-scanning.
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            runCatching { s.capture(b.build(), captureCallback, handler) }
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            repeat(false)
        }
    }

    // ---- PHOTO mode: still-capture session + one-shot capture (reuses the open device) ----

    /**
     * Enter PHOTO mode: reconfigure the PRIMARY session to add the still-capture outputs (JPEG/RAW
     * ImageReader surfaces) alongside the GL preview. This is a session reconfigure on the SAME open
     * device — not a device reopen — so it is fast and preserves zoom/manual/WB/facing. The video
     * recording path is untouched (mode switch is blocked while recording by the ViewModel).
     */
    fun enterPhotoMode(surfaces: List<Surface>) {
        handler.post {
            synchronized(lock) {
                if (isClosing) return@synchronized
                photoMode = true
                photoSurfaces = surfaces
                reconfigureBackLocked()
            }
        }
    }

    /** Return to VIDEO mode: reconfigure the primary session to GL-only (exactly the video session). */
    fun enterVideoMode() {
        handler.post {
            synchronized(lock) {
                if (isClosing) return@synchronized
                photoMode = false
                photoSurfaces = emptyList()
                reconfigureBackLocked()
            }
        }
    }

    /** Rebuild the primary session with the current outputs (preview + any photo readers). */
    private fun reconfigureBackLocked() {
        val device = backDevice ?: return
        val preview = backSurface ?: return
        runCatching { backSession?.stopRepeating() }
        runCatching { backSession?.close() }
        backSession = null
        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(preview) }
            (lens ?: caps.back)?.let { applyStabilization(builder, it) }
            val outputs = ArrayList<OutputConfiguration>().apply {
                add(OutputConfiguration(preview))
                photoSurfaces.forEach { add(OutputConfiguration(it)) }
            }
            val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        synchronized(lock) {
                            if (isClosing) { runCatching { session.close() }; return }
                            backSession = session
                            backBuilder = builder
                            applyBackDefaults(builder)
                            repeat(front = false)
                        }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        runCatching { session.close() }
                        if (!isClosing) onError?.invoke("Couldn't configure photo session")
                    }
                })
            runCatching { config.setSessionParameters(builder.build()) }
            device.createCaptureSession(config)
        } catch (e: Exception) {
            onError?.invoke("Photo session failed: ${e.message}")
        }
    }

    /**
     * Issue ONE still capture targeting the JPEG (+ optional RAW) reader. Inherits the live zoom/manual/
     * WB so the still matches the preview; JPEG_ORIENTATION = 0 (the processor normalizes orientation
     * deterministically). [onCaptureResult] delivers the TotalCaptureResult for real EXIF metadata.
     *
     * Flash: ON/AUTO use the AE flash modes so the HAL meters and fires the flash. A dedicated AE
     * precapture state machine is a documented refinement [needs device]; auto-exposure flash modes
     * trigger the HAL flash routine on the majority of devices.
     */
    fun capturePhoto(
        config: com.twintake.camera.photo.PhotoConfig,
        jpegSurface: Surface,
        rawSurface: Surface?,
        onCaptureResult: (TotalCaptureResult) -> Unit,
        onError: (String) -> Unit,
        burstCount: Int = 1,
    ) {
        handler.post {
            synchronized(lock) {
                if (isClosing) return@synchronized
                val device = backDevice ?: run { onError("Camera not ready"); return@synchronized }
                val session = backSession ?: run { onError("Camera not ready"); return@synchronized }
                val l = lens ?: caps.back ?: run { onError("No camera available"); return@synchronized }
                try {
                    val b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(jpegSurface)
                        rawSurface?.let { addTarget(it) }
                        set(CaptureRequest.JPEG_ORIENTATION, 0)
                        set(CaptureRequest.JPEG_QUALITY, config.jpegQuality.coerceIn(1, 100).toByte())
                    }
                    applyZoom(b, l)
                    applyManual(b, l)
                    applyPhotoFlash(b, l, config.flash)
                    if (!manual.focusMf && !aeAfLock) {
                        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    }
                    val callback = object : CameraCaptureSession.CaptureCallback() {
                        private var sent = false
                        override fun onCaptureCompleted(s: CameraCaptureSession, req: CaptureRequest, result: TotalCaptureResult) {
                            if (!sent) { sent = true; onCaptureResult(result) }   // metadata from the first frame
                        }
                        override fun onCaptureFailed(s: CameraCaptureSession, req: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                            onError("Capture failed")
                        }
                    }
                    val n = burstCount.coerceIn(1, 12)
                    if (n <= 1) {
                        session.capture(b.build(), callback, handler)
                    } else {
                        // Burst for multi-frame enhancement: capture FULL SENSOR (no hardware zoom) so the
                        // frames carry real subpixel detail — a HAL-zoomed JPEG is already upscaled/soft and
                        // super-resolution cannot recover information that isn't there. The zoom is applied
                        // as a software crop in the enhancer. RAW only on the first frame.
                        applyFullSensorZoom(b, l)   // override the applyZoom above for the first frame
                        val requests = ArrayList<CaptureRequest>(n)
                        for (i in 0 until n) {
                            if (i == 0) requests += b.build()
                            else requests += device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(jpegSurface)
                                set(CaptureRequest.JPEG_ORIENTATION, 0)
                                set(CaptureRequest.JPEG_QUALITY, config.jpegQuality.coerceIn(1, 100).toByte())
                                applyFullSensorZoom(this, l); applyManual(this, l)
                                if (!manual.focusMf && !aeAfLock) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                            }.build()
                        }
                        session.captureBurst(requests, callback, handler)
                    }
                } catch (e: Exception) {
                    onError("Couldn't capture photo: ${e.message}")
                }
            }
        }
    }

    private fun applyPhotoFlash(b: CaptureRequest.Builder, l: LensCapabilities, flash: com.twintake.camera.domain.PhotoFlash) {
        if (!l.hasFlash) return
        try {
            if (manual.isManualExposure) {
                // AE is off in manual exposure: fire the flash directly for ON, off otherwise.
                b.set(CaptureRequest.FLASH_MODE,
                    if (flash == com.twintake.camera.domain.PhotoFlash.ON) CaptureRequest.FLASH_MODE_SINGLE else CaptureRequest.FLASH_MODE_OFF)
                return
            }
            when (flash) {
                com.twintake.camera.domain.PhotoFlash.OFF -> {
                    b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                com.twintake.camera.domain.PhotoFlash.ON -> {
                    b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                }
                com.twintake.camera.domain.PhotoFlash.AUTO -> {
                    b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)
                }
            }
        } catch (e: Exception) {
            // Unsupported flash key on this HAL: leave defaults; never crash.
        }
    }

    /** Must be called under [lock] on the camera thread. Stops repeating, then closes session+device. */
    private fun closeInternalLocked() {
        isClosing = true
        opened = false
        runCatching { backSession?.stopRepeating() }
        runCatching { frontSession?.stopRepeating() }
        runCatching { backSession?.close() }
        runCatching { frontSession?.close() }
        runCatching { backDevice?.close() }
        runCatching { frontDevice?.close() }
        backSession = null; frontSession = null; backDevice = null; frontDevice = null
        backBuilder = null; frontBuilder = null
        photoMode = false; photoSurfaces = emptyList()
        render.releaseFront()
        frontSurface = null
    }

    fun close() {
        if (::handler.isInitialized) handler.post { synchronized(lock) { closeInternalLocked() } }
    }

    fun release() {
        close()
        if (::thread.isInitialized) thread.quitSafely()
    }
}
