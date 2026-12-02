package com.twintake.camera.photo

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.twintake.camera.data.PhotoRepository
import com.twintake.camera.domain.PhotoOutputPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the still-capture ImageReader and turns one captured JPEG into the planned aspect outputs.
 * Captures are serialized (one in flight); the ImageReader callback acquires the image, copies its
 * bytes, and CLOSES it immediately (never starves the buffer), then processes + saves off the main
 * thread so the GL preview is never blocked. The TotalCaptureResult from the camera engine provides the
 * real EXIF metadata. Phase B handles JPEG/HEIC; RAW/Ultra HDR/burst are Phase C.
 */
class PhotoCaptureEngine(
    context: Context,
    repository: PhotoRepository,
) {
    private val appContext = context.applicationContext
    private val thread = HandlerThread("TwinTake-Photo").apply { start() }
    private val handler = Handler(thread.looper)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generator = PhotoOutputGenerator(appContext, repository)

    private var jpegReader: ImageReader? = null
    private var config: PhotoConfig? = null
    private var plan: PhotoOutputPlan? = null
    private var saveToGallery = true
    private var callback: ((PhotoCaptureResult) -> Unit)? = null
    @Volatile private var pendingResult: TotalCaptureResult? = null

    @Volatile var busy = false
        private set

    /** Create the JPEG reader for [config] and return its surface(s) for the camera session. */
    fun configure(config: PhotoConfig): List<Surface> {
        closeReaders()
        val reader = ImageReader.newInstance(config.captureSize.width, config.captureSize.height, ImageFormat.JPEG, 2)
        reader.setOnImageAvailableListener({ r -> onImage(r) }, handler)
        jpegReader = reader
        return listOf(reader.surface)
    }

    val jpegSurface: Surface? get() = jpegReader?.surface

    /** Arm a capture. Returns false if one is already in flight (debounce). */
    fun beginCapture(config: PhotoConfig, plan: PhotoOutputPlan, saveToGallery: Boolean, onResult: (PhotoCaptureResult) -> Unit): Boolean {
        if (busy) return false
        busy = true
        this.config = config
        this.plan = plan
        this.saveToGallery = saveToGallery
        this.callback = onResult
        this.pendingResult = null
        return true
    }

    /** Delivered by CameraEngine.capturePhoto's capture callback (real exposure metadata). */
    fun onCaptureResult(result: TotalCaptureResult) {
        pendingResult = result
    }

    /** Called when the camera reports the capture failed, so the shutter re-arms. */
    fun captureFailed(message: String) {
        val pl = plan
        val cb = callback
        busy = false
        if (pl != null && cb != null) {
            cb(PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = message))
        }
    }

    private fun onImage(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        val bytes = try {
            val buf = image.planes[0].buffer
            val arr = ByteArray(buf.remaining())
            buf.get(arr)
            arr
        } catch (e: Exception) {
            null
        } finally {
            image.close()   // ALWAYS close, even on copy failure, so the pipeline never stalls.
        }
        val cfg = config
        val pl = plan
        if (bytes == null || cfg == null || pl == null) {
            busy = false
            if (pl != null) callback?.invoke(PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = "Couldn't read the photo"))
            return
        }
        val meta = extractMeta(pendingResult)
        val cb = callback
        val gallery = saveToGallery
        scope.launch {
            val result = try {
                val processed = PhotoProcessor.process(bytes, cfg, pl)
                generator.save(processed, null, meta, pl, cfg, gallery)
            } catch (e: Exception) {
                PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = e.message ?: "Photo processing failed")
            }
            withContext(Dispatchers.Main) { cb?.invoke(result) }
            busy = false
        }
    }

    private fun extractMeta(result: TotalCaptureResult?): CaptureMeta {
        if (result == null) return CaptureMeta()
        return CaptureMeta(
            iso = runCatching { result.get(CaptureResult.SENSOR_SENSITIVITY) }.getOrNull(),
            shutterNs = runCatching { result.get(CaptureResult.SENSOR_EXPOSURE_TIME) }.getOrNull(),
            aperture = runCatching { result.get(CaptureResult.LENS_APERTURE) }.getOrNull(),
            focalLengthMm = runCatching { result.get(CaptureResult.LENS_FOCAL_LENGTH) }.getOrNull(),
            evStops = null,   // AE compensation is in device steps; not converted to stops here (never invented).
            timestampMillis = System.currentTimeMillis(),
        )
    }

    fun closeReaders() {
        runCatching { jpegReader?.close() }
        jpegReader = null
    }

    fun release() {
        closeReaders()
        scope.cancel()
        thread.quitSafely()
    }
}
