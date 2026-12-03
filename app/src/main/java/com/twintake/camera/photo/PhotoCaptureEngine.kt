package com.twintake.camera.photo

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.twintake.camera.data.PhotoRepository
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoOutputPlan
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream

/**
 * Owns the still-capture ImageReaders and turns ONE captured frame into the planned aspect outputs plus
 * an optional genuine RAW DNG. Captures are serialized (one in flight). Image callbacks acquire, copy,
 * and CLOSE images immediately (never starve buffers); processing + saving run off the main thread so
 * the GL preview is never blocked.
 *
 * Iteration 23:
 *  - Ultra HDR uses a JPEG_R reader (the decoded frame carries a gain map preserved by the processor).
 *  - RAW adds a RAW_SENSOR reader at the sensor's RAW size; the DNG is written with [DngCreator] from the
 *    matching TotalCaptureResult. The image and the result may arrive in either order, so both are
 *    awaited (bounded) before the DNG is written. JPEG and RAW come from the SAME capture sequence.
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
    private var rawReader: ImageReader? = null
    private var config: PhotoConfig? = null
    private var plan: PhotoOutputPlan? = null
    private var saveToGallery = true
    private var callback: ((PhotoCaptureResult) -> Unit)? = null
    private var characteristics: CameraCharacteristics? = null

    @Volatile private var pendingResult: TotalCaptureResult? = null
    private var rawImage: Image? = null
    private var resultDeferred: CompletableDeferred<TotalCaptureResult?>? = null
    private var rawDeferred: CompletableDeferred<File?>? = null

    @Volatile var busy = false
        private set

    // Multi-frame burst accumulation (Iteration 25). Frames are drained + copied immediately; when the
    // expected count arrives (or a bounded timeout fires) the burst is enhanced off the main thread.
    private val burstBuffer = ArrayList<ByteArray>()
    @Volatile private var burstBase: ByteArray? = null
    @Volatile private var burstExpected = 1
    private val burstTimeout = Runnable { finishBurst() }

    /** Create the JPEG (or JPEG_R) reader and optional RAW reader; return their surfaces for the session. */
    fun configure(config: PhotoConfig, characteristics: CameraCharacteristics? = null): List<Surface> {
        closeReaders()
        this.characteristics = characteristics
        val jpegFormat = if (config.format == PhotoFormat.ULTRA_HDR && Build.VERSION.SDK_INT >= 34) ImageFormat.JPEG_R else ImageFormat.JPEG
        val maxImages = if (config.burstFrames > 1) 4 else 2
        val reader = ImageReader.newInstance(config.captureSize.width, config.captureSize.height, jpegFormat, maxImages)
        reader.setOnImageAvailableListener({ r -> onJpeg(r) }, handler)
        jpegReader = reader
        val surfaces = ArrayList<Surface>(2)
        surfaces += reader.surface
        val rawSize = config.rawSize
        if (config.rawEnabled && rawSize != null) {
            val raw = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2)
            raw.setOnImageAvailableListener({ r -> onRaw(r) }, handler)
            rawReader = raw
            surfaces += raw.surface
        }
        return surfaces
    }

    val jpegSurface: Surface? get() = jpegReader?.surface
    val rawSurface: Surface? get() = rawReader?.surface

    /** Arm a capture. Returns false if one is already in flight (debounce). */
    fun beginCapture(config: PhotoConfig, plan: PhotoOutputPlan, saveToGallery: Boolean, onResult: (PhotoCaptureResult) -> Unit): Boolean {
        if (busy) return false
        busy = true
        this.config = config
        this.plan = plan
        this.saveToGallery = saveToGallery
        this.callback = onResult
        this.pendingResult = null
        this.rawImage = null
        handler.removeCallbacks(burstTimeout)
        burstBuffer.clear()
        burstBase = null
        burstExpected = config.burstFrames.coerceIn(1, 12)
        this.resultDeferred = CompletableDeferred()
        this.rawDeferred = CompletableDeferred<File?>().apply { if (!config.rawEnabled || config.rawSize == null) complete(null) }
        return true
    }

    /** Delivered by CameraEngine.capturePhoto's capture callback (real exposure metadata + DNG source). */
    fun onCaptureResult(result: TotalCaptureResult) {
        pendingResult = result
        resultDeferred?.complete(result)
        maybeWriteDng()
    }

    /** Called when the camera reports the capture failed, so the shutter re-arms and awaits unblock. */
    fun captureFailed(message: String) {
        val pl = plan
        val cb = callback
        resultDeferred?.complete(null)
        rawDeferred?.complete(null)
        rawImage?.let { runCatching { it.close() } }; rawImage = null
        handler.removeCallbacks(burstTimeout)
        burstBuffer.clear(); burstBase = null
        busy = false
        if (pl != null && cb != null) cb(PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = message))
    }

    private fun onRaw(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        rawImage = image
        maybeWriteDng()
    }

    /** Write the DNG once BOTH the RAW image and the capture result are present (either order). */
    private fun maybeWriteDng() {
        val img = rawImage ?: return
        val result = pendingResult ?: return
        val deferred = rawDeferred ?: return
        val ch = characteristics
        rawImage = null   // take ownership so a second callback can't double-close
        if (ch == null) { runCatching { img.close() }; deferred.complete(null); return }
        scope.launch {
            val file = try {
                val dir = File(appContext.cacheDir, "photo").apply { mkdirs() }
                val tmp = File(dir, "raw_${System.currentTimeMillis()}.dng")
                val dng = DngCreator(ch, result)
                try {
                    FileOutputStream(tmp).use { out -> dng.writeImage(out, img) }
                } finally {
                    runCatching { dng.close() }
                }
                if (tmp.exists() && tmp.length() > 0) tmp else null
            } catch (e: Exception) {
                null
            } finally {
                runCatching { img.close() }   // ALWAYS close the RAW image
            }
            deferred.complete(file)
        }
    }

    private fun onJpeg(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        val bytes = try {
            val buf = image.planes[0].buffer
            val arr = ByteArray(buf.remaining())
            buf.get(arr)
            arr
        } catch (e: Exception) {
            null
        } finally {
            image.close()
        }
        val cfg = config
        val pl = plan
        if (bytes == null || cfg == null || pl == null) {
            busy = false
            if (pl != null) callback?.invoke(PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = "Couldn't read the photo"))
            return
        }
        if (burstExpected <= 1) {
            processSingle(bytes)
            return
        }
        // Burst: accumulate until the expected count, with a bounded timeout so a stalled HAL never hangs.
        burstBuffer += bytes
        if (burstBase == null) {
            burstBase = bytes
            handler.postDelayed(burstTimeout, 2_500)
        }
        if (burstBuffer.size >= burstExpected) {
            handler.removeCallbacks(burstTimeout)
            finishBurst()
        }
    }

    /** Ordinary single-frame capture → process → save (the proven path, unchanged behavior). */
    private fun processSingle(bytes: ByteArray) {
        val cfg = config ?: return
        val pl = plan ?: return
        val cb = callback
        val gallery = saveToGallery
        val resultD = resultDeferred
        val rawD = rawDeferred
        scope.launch {
            val result = try {
                val captureResult = withTimeoutOrNull(5_000) { resultD?.await() }
                val meta = extractMeta(captureResult)
                val tempDir = File(appContext.cacheDir, "photo").apply { mkdirs() }
                val processed = PhotoProcessor.process(bytes, cfg, pl, tempDir)
                val rawFile = withTimeoutOrNull(10_000) { rawD?.await() }
                generator.save(processed, rawFile, meta, pl, cfg, gallery)
            } catch (e: Exception) {
                PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = e.message ?: "Photo processing failed")
            }
            withContext(Dispatchers.Main) { cb?.invoke(result) }
            busy = false
        }
    }

    /** Enhance the accumulated burst (or fall back to the base frame) and save. Runs off the main thread. */
    private fun finishBurst() {
        val cfg = config ?: return
        val pl = plan ?: return
        val cb = callback
        val gallery = saveToGallery
        val resultD = resultDeferred
        val frames = ArrayList(burstBuffer)
        val base = burstBase ?: frames.firstOrNull()
        burstBuffer.clear()
        burstBase = null
        if (base == null) {
            busy = false
            cb?.invoke(PhotoCaptureResult(false, pl.project, pl.takeNumber, emptyList(), error = "No photo captured"))
            return
        }
        scope.launch {
            val result = try {
                val captureResult = withTimeoutOrNull(5_000) { resultD?.await() }
                val meta = extractMeta(captureResult)
                val tempDir = File(appContext.cacheDir, "photo").apply { mkdirs() }
                val enhanced = PhotoEnhancer.enhance(frames, base, cfg, pl, tempDir, cfg.totalZoom) { !isActive }
                // Graceful fallback: if enhancement declines/fails, the ordinary base-frame result is kept.
                val processed = enhanced ?: PhotoProcessor.process(base, cfg, pl, tempDir)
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
            evStops = null,
            timestampMillis = System.currentTimeMillis(),
        )
    }

    fun closeReaders() {
        handler.removeCallbacks(burstTimeout)
        burstBuffer.clear(); burstBase = null
        runCatching { jpegReader?.close() }; jpegReader = null
        runCatching { rawReader?.close() }; rawReader = null
        rawImage?.let { runCatching { it.close() } }; rawImage = null
    }

    fun release() {
        closeReaders()
        scope.cancel()
        thread.quitSafely()
    }
}
