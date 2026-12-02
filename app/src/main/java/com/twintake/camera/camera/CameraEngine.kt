package com.twintake.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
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
    private var lastResult: CaptureResult? = null
    private var opened = false

    var onError: ((String) -> Unit)? = null
    var onOpened: (() -> Unit)? = null

    fun start() {
        thread = HandlerThread("TwinTake-Camera").apply { start() }
        handler = Handler(thread.looper)
    }

    @SuppressLint("MissingPermission")
    fun open(lensMode: LensMode, facingFront: Boolean, streamSize: Size, fps: Int, stabilization: Boolean) {
        closeInternal()
        this.streamSize = streamSize
        this.fps = fps
        this.stabilization = stabilization
        val primary = if (facingFront) caps.front else caps.back
        if (primary == null) { onError?.invoke("No camera available"); return }
        lens = primary
        render.setBufferSize(streamSize.width, streamSize.height)
        backSurface = render.awaitInputSurface()

        if (lensMode == LensMode.FRONT_BACK && caps.hasConcurrent && Build.VERSION.SDK_INT >= 30) {
            frontSurface = render.frontInputSurface()
            openDevice(caps.back!!.id, isFront = false)
            openDevice(caps.front!!.id, isFront = true)
        } else {
            openDevice(primary.id, isFront = facingFront)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openDevice(id: String, isFront: Boolean) {
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (isFront) { frontDevice = camera; createSession(camera, frontSurface!!, front = true) }
                    else { backDevice = camera; createSession(camera, backSurface!!, front = false) }
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); onError?.invoke("Camera disconnected") }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    onError?.invoke("Camera error ($error)")
                }
            }, handler)
        } catch (e: SecurityException) {
            onError?.invoke("Camera permission needed")
        } catch (e: Exception) {
            onError?.invoke("Couldn't open camera: ${e.message}")
        }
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
                        if (front) { frontSession = session; frontBuilder = builder; applyFrontDefaults(builder) }
                        else { backSession = session; backBuilder = builder; applyBackDefaults(builder) }
                        repeat(front)
                        if (!front && !opened) { opened = true; onOpened?.invoke() }
                        if (front && backSession != null && !opened) { opened = true; onOpened?.invoke() }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError?.invoke("Couldn't configure the camera session")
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
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps, fps))
        applyStabilization(builder, l)
        applyZoom(builder, l)
        applyManual(builder, l)
        applyTorch(builder, l)
    }

    private fun applyFrontDefaults(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps, fps))
        caps.front?.let { applyStabilization(builder, it) }
    }

    private fun applyStabilization(builder: CaptureRequest.Builder, l: LensCapabilities) {
        if (!stabilization) {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            return
        }
        // Prefer PREVIEW_STABILIZATION (API 33+): it warps the stream we feed to GL and lets the
        // HAL combine hardware + software stabilization, overriding OIS. Fall back to classic ON,
        // then OIS alone. This is set at every resolution/fps; where the HAL can't stabilize 4K60
        // it reports OFF and the gyro EIS crop (GyroStabilizer -> GL warp) keeps footage steady.
        when {
            l.hasPreviewStabilization && Build.VERSION.SDK_INT >= 33 -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
            }
            l.hasVideoEis -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            }
            l.hasOis -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
            }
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
    }

    private fun applyTorch(builder: CaptureRequest.Builder, l: LensCapabilities) {
        if (l.hasFlash) {
            builder.set(CaptureRequest.FLASH_MODE,
                if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        }
    }

    private fun repeat(front: Boolean) {
        try {
            if (front) {
                val b = frontBuilder ?: return
                frontSession?.setRepeatingRequest(b.build(), null, handler)
            } else {
                val b = backBuilder ?: return
                backSession?.setRepeatingRequest(b.build(), captureCallback, handler)
            }
        } catch (e: Exception) {
            onError?.invoke("Capture failed: ${e.message}")
        }
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            lastResult = result
        }
    }

    // ---- Public controls (called from the ViewModel; hop to the camera thread) ----

    fun setHardwareZoom(ratio: Float) {
        hardwareZoom = ratio
        handler.post { lens?.let { l -> backBuilder?.let { applyZoom(it, l); repeat(false) } } }
    }

    fun setManual(state: ManualState) {
        manual = state
        handler.post { lens?.let { l -> backBuilder?.let { applyManual(it, l); repeat(false) } } }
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

    /** Tap-to-focus at normalized preview coordinates (0..1). */
    fun tapFocus(nx: Float, ny: Float) {
        handler.post {
            val l = lens ?: return@post
            val b = backBuilder ?: return@post
            val active = l.sensorPixelSize
            val size = (active.width * 0.1f).toInt().coerceAtLeast(1)
            val cx = (nx * active.width).toInt().coerceIn(0, active.width - size)
            val cy = (ny * active.height).toInt().coerceIn(0, active.height - size)
            val region = MeteringRectangle(cx, cy, size, size, MeteringRectangle.METERING_WEIGHT_MAX)
            b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
            b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            repeat(false)
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
        }
    }

    private fun closeInternal() {
        opened = false
        runCatching { backSession?.close() }
        runCatching { frontSession?.close() }
        runCatching { backDevice?.close() }
        runCatching { frontDevice?.close() }
        backSession = null; frontSession = null; backDevice = null; frontDevice = null
        backBuilder = null; frontBuilder = null
        render.releaseFront()
        frontSurface = null
    }

    fun close() {
        if (::handler.isInitialized) handler.post { closeInternal() }
    }

    fun release() {
        close()
        if (::thread.isInitialized) thread.quitSafely()
    }
}
