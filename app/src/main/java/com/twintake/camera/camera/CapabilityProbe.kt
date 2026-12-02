package com.twintake.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Size
import com.twintake.camera.domain.FormatCapabilities
import kotlin.math.max

/** Everything we need to know about one physical/logical camera before offering features. */
data class LensCapabilities(
    val id: String,
    val front: Boolean,
    val sensorOrientation: Int,
    val sensorPixelSize: Size,          // active array, for crop math reference
    val zoomMin: Float,
    val zoomMax: Float,
    val hasZoomRatio: Boolean,          // CONTROL_ZOOM_RATIO (API 30+)
    val hasFlash: Boolean,
    val hasOis: Boolean,
    val hasVideoEis: Boolean,
    val hasPreviewStabilization: Boolean,   // CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION (API 33+)
    val hasManualSensor: Boolean,
    val hasManualPostProcessing: Boolean,
    /** LENS_INFO_MINIMUM_FOCUS_DISTANCE in diopters; 0 = fixed-focus (no manual focus). */
    val minFocusDistance: Float,
    /** SENSOR_INFO_TIMESTAMP_SOURCE == REALTIME: frame timestamps are boottime, not System.nanoTime. */
    val timestampRealtime: Boolean,
    /** CONTROL_MAX_REGIONS_AF: how many AF metering regions the lens accepts (0 = none). */
    val maxRegionsAf: Int,
    val isoRange: IntRange,
    val exposureRangeNs: LongRange,
    val aeCompStep: Float,
    val aeCompRange: IntRange,
    val videoSizes: List<Size>,         // PRIVATE output sizes, largest first
    val maxFpsBySize: Map<Size, Int>,
    val aeFpsRanges: List<Pair<Int, Int>> = emptyList(),   // CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
    val photo: com.twintake.camera.domain.PhotoCapabilities = com.twintake.camera.domain.PhotoCapabilities(),
) {
    /** Manual focus (LENS_FOCUS_DISTANCE) is only offered when the lens reports a non-zero minimum. */
    val hasManualFocus: Boolean get() = minFocusDistance > 0f
    /**
     * Pick the AE target FPS range that best LOCKS the requested frame rate so auto-exposure can't
     * silently drop FPS mid-recording. Prefer an exact [target, target]; otherwise the range whose
     * lower bound is highest (closest to a lock) while still reaching target.
     */
    fun bestFpsRange(target: Int): Pair<Int, Int> {
        if (aeFpsRanges.isEmpty()) return target to target
        aeFpsRanges.firstOrNull { it.first == target && it.second == target }?.let { return it }
        val capable = aeFpsRanges.filter { it.first <= target && it.second >= target }
        if (capable.isNotEmpty()) {
            return capable.sortedWith(compareByDescending<Pair<Int, Int>> { it.first }.thenBy { it.second }).first()
        }
        return aeFpsRanges.maxByOrNull { it.second } ?: (target to target)
    }
}

data class DeviceCapabilities(
    val back: LensCapabilities?,
    val front: LensCapabilities?,
    val concurrentPair: Pair<String, String>?,   // (backId, frontId) if declared
    val supportsHevc: Boolean,
    val format: FormatCapabilities,
) {
    val hasConcurrent: Boolean get() = concurrentPair != null
}

/**
 * Probes Camera2 characteristics + the encoder list once at startup. Every feature the UI offers
 * is gated on this — we never present an option the phone can't deliver.
 */
object CapabilityProbe {

    fun probe(context: Context): DeviceCapabilities {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = runCatching { manager.cameraIdList }.getOrDefault(emptyArray())
        var back: LensCapabilities? = null
        var front: LensCapabilities? = null
        for (id in ids) {
            val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = ch.get(CameraCharacteristics.LENS_FACING)
            val lens = readLens(id, ch)
            when (facing) {
                CameraCharacteristics.LENS_FACING_BACK -> if (back == null || lens.zoomMax > back.zoomMax) back = lens
                CameraCharacteristics.LENS_FACING_FRONT -> if (front == null) front = lens
            }
        }

        val pair = findConcurrentPair(manager, back, front)
        val enc = probeEncoders()
        val streamCaps = back?.let { streamFpsCaps(it) } ?: FormatCapabilities()

        val format = FormatCapabilities(
            supports4k = enc.supports4k && streamCaps.supports4k,
            supports4k60 = enc.supports4k60 && streamCaps.supports4k60,
            supports1080p60 = enc.supports1080p60 && streamCaps.supports1080p60,
            concurrentFrontBack = pair != null,
            concurrentMaxFps = 30,
        )
        return DeviceCapabilities(back, front, pair, enc.hevc, format)
    }

    private fun readLens(id: String, ch: CameraCharacteristics): LensCapabilities {
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.PRIVATE)?.sortedByDescending { it.width * it.height }
            ?: emptyList()
        val facing = ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        val orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val active = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE) ?: Size(4032, 3024)

        val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val manualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val manualPost = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)

        var zoomMin = 1f
        var zoomMax = 1f
        var hasZoomRatio = false
        if (Build.VERSION.SDK_INT >= 30) {
            val range = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) {
                zoomMin = range.lower
                zoomMax = range.upper
                hasZoomRatio = true
            }
        }
        if (!hasZoomRatio) {
            // Crop-region digital zoom ceiling from the active array vs max crop.
            val maxDigital = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
            zoomMax = max(1f, maxDigital)
        }

        val ois = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
        val eisModes = ch.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val eis = eisModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        val previewStab = Build.VERSION.SDK_INT >= 33 &&
            eisModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
        val flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

        val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val tsSource = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)
        val realtime = tsSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
        val maxAf = ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val iso = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exp = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val step = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val aeRange = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeFpsRanges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.map { it.lower to it.upper } ?: emptyList()

        // Probe EVERY output size's min frame duration (not just the first 12): a 1080p60-capable size
        // can sit deep in the list, and truncating falsely denied genuine high-FPS (P10).
        val fpsBySize = HashMap<Size, Int>()
        for (s in sizes) {
            val minNs = runCatching { map?.getOutputMinFrameDuration(ImageFormat.PRIVATE, s) }.getOrNull() ?: 0L
            fpsBySize[s] = if (minNs > 0) (1_000_000_000L / minNs).toInt().coerceAtMost(120) else 30
        }

        return LensCapabilities(
            id = id, front = facing, sensorOrientation = orientation, sensorPixelSize = active,
            zoomMin = zoomMin, zoomMax = zoomMax, hasZoomRatio = hasZoomRatio,
            hasFlash = flash, hasOis = ois, hasVideoEis = eis, hasPreviewStabilization = previewStab,
            hasManualSensor = manualSensor, hasManualPostProcessing = manualPost,
            minFocusDistance = minFocus,
            timestampRealtime = realtime,
            maxRegionsAf = maxAf,
            isoRange = (iso?.lower ?: 100)..(iso?.upper ?: 3200),
            exposureRangeNs = (exp?.lower ?: 1_000L)..(exp?.upper ?: 1_000_000_000L),
            aeCompStep = step?.toFloat() ?: (1f / 3f),
            aeCompRange = (aeRange?.lower ?: -6)..(aeRange?.upper ?: 6),
            videoSizes = sizes, maxFpsBySize = fpsBySize, aeFpsRanges = aeFpsRanges,
            photo = probePhoto(map, caps, flash, runCatching { ch.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES) }.getOrNull() ?: IntArray(0)),
        )
    }

    /** Probe still-image output formats + scene modes so PHOTO mode only offers what the lens delivers. */
    private fun probePhoto(map: StreamConfigurationMap?, caps: IntArray, hasFlash: Boolean, sceneModes: IntArray): com.twintake.camera.domain.PhotoCapabilities {
        fun sizes(fmt: Int): List<com.twintake.camera.domain.PhotoSize> = runCatching {
            map?.getOutputSizes(fmt)?.map { com.twintake.camera.domain.PhotoSize(it.width, it.height) }
                ?.sortedByDescending { it.width.toLong() * it.height } ?: emptyList()
        }.getOrDefault(emptyList())

        val jpeg = sizes(ImageFormat.JPEG)
        val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val raw = if (hasRaw) sizes(ImageFormat.RAW_SENSOR) else emptyList()
        val heic = sizes(ImageFormat.HEIC)
        val jpegR = if (Build.VERSION.SDK_INT >= 34) sizes(ImageFormat.JPEG_R) else emptyList()
        return com.twintake.camera.domain.PhotoCapabilities(
            jpegSizes = jpeg, rawSizes = raw, heicSizes = heic, jpegRSizes = jpegR,
            hasRaw = hasRaw, hasFlash = hasFlash,
            supportsNightScene = sceneModes.contains(CameraCharacteristics.CONTROL_SCENE_MODE_NIGHT),
            supportsHdrScene = sceneModes.contains(CameraCharacteristics.CONTROL_SCENE_MODE_HDR),
            heicSoftwareEncodable = heifEncoderPresent,
        )
    }

    /**
     * A genuine HEIF still encoder exists: an HEVC video encoder (HeifWriter uses it) or a dedicated
     * image/vnd.android.heic encoder. This is what makes SOFTWARE HEIF possible even when the camera HAL
     * advertises no native HEIC output stream (the common case on ColorOS). Cached (probed once).
     */
    private val heifEncoderPresent: Boolean by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals("image/vnd.android.heic", true) || it.equals("video/hevc", true)
                }
            }
        }.getOrDefault(false)
    }

    // ---- Developer capability diagnostic (P0-E, Iteration 23) ----

    /**
     * Probe EVERY camera into a developer-readable [com.twintake.camera.domain.CameraDiagnosticReport].
     * Never shown in the normal camera UI; saved to a file and exposed via a debug screen. All values
     * are real probed characteristics — nothing invented.
     */
    fun probeDiagnostics(context: Context): com.twintake.camera.domain.CameraDiagnosticReport {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = runCatching { manager.cameraIdList }.getOrDefault(emptyArray())
        val cams = ids.mapNotNull { id ->
            val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return@mapNotNull null
            readDiagnostic(id, ch)
        }
        val pairs = runCatching {
            if (Build.VERSION.SDK_INT >= 30) manager.concurrentCameraIds.map { it.joinToString(",") } else emptyList()
        }.getOrDefault(emptyList())
        return com.twintake.camera.domain.CameraDiagnosticReport(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidSdk = Build.VERSION.SDK_INT,
            hevcEncoderPresent = heifEncoderPresent,
            concurrentPairs = pairs,
            cameras = cams,
        )
    }

    /** Save the diagnostic report to app-external files (developer-accessible via adb / a file manager). */
    fun saveDiagnostic(context: Context, report: com.twintake.camera.domain.CameraDiagnosticReport): java.io.File? {
        return runCatching {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val f = java.io.File(dir, "camera-diagnostic.txt")
            f.writeText(report.toText())
            f
        }.getOrNull()
    }

    private fun readDiagnostic(id: String, ch: CameraCharacteristics): com.twintake.camera.domain.CameraDiagnostic {
        fun sz(fmt: Int): List<com.twintake.camera.domain.PhotoSize> = runCatching {
            ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(fmt)
                ?.map { com.twintake.camera.domain.PhotoSize(it.width, it.height) }
                ?.sortedByDescending { it.width.toLong() * it.height } ?: emptyList()
        }.getOrDefault(emptyList())
        fun rect(r: Rect?): com.twintake.camera.domain.PhotoSize? = r?.let { com.twintake.camera.domain.PhotoSize(it.width(), it.height()) }

        val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> "Front"
            CameraCharacteristics.LENS_FACING_BACK -> "Back"
            else -> "External"
        }
        val logical = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        val physical = runCatching { ch.physicalCameraIds.toList() }.getOrDefault(emptyList())
        val hwLevel = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }
        val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val iso = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exp = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val afModes = (ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)).map { afName(it) }
        val drProfiles: List<String> = if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                // REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES_MAP is @hide in the public SDK, so resolve the
                // key by its documented AOSP name via reflection (public API only; no privileged access).
                val field = CameraCharacteristics::class.java.getDeclaredField("REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES_MAP")
                @Suppress("UNCHECKED_CAST")
                val key = field.get(null) as CameraCharacteristics.Key<Map<Long, Long>>
                val m = ch.get(key)
                m?.keys?.map { drName(it) } ?: emptyList<String>()
            }.getOrDefault(emptyList())
        } else emptyList()
        val zoomRange = if (Build.VERSION.SDK_INT >= 30) ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
        return com.twintake.camera.domain.CameraDiagnostic(
            id = id, facing = facing, logicalMultiCamera = logical, physicalIds = physical,
            hardwareLevel = hwLevel,
            sensorOrientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            activeArray = rect(ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)),
            pixelArray = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.let { com.twintake.camera.domain.PhotoSize(it.width, it.height) },
            jpegSizes = sz(ImageFormat.JPEG),
            rawSupported = hasRaw, rawSizes = if (hasRaw) sz(ImageFormat.RAW_SENSOR) else emptyList(),
            heicSizes = sz(ImageFormat.HEIC),
            jpegRSizes = if (Build.VERSION.SDK_INT >= 34) sz(ImageFormat.JPEG_R) else emptyList(),
            heicSoftwareEncodable = heifEncoderPresent,
            dynamicRangeProfiles = drProfiles,
            manualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR),
            manualPostProcessing = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING),
            exposureRangeNs = exp?.let { it.lower..it.upper },
            isoRange = iso?.let { it.lower..it.upper },
            afModes = afModes,
            minFocusDistanceDiopters = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            zoomRatioMin = zoomRange?.lower, zoomRatioMax = zoomRange?.upper,
            maxDigitalZoom = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f,
        )
    }

    private fun afName(mode: Int): String = when (mode) {
        CaptureRequest.CONTROL_AF_MODE_OFF -> "OFF"
        CaptureRequest.CONTROL_AF_MODE_AUTO -> "AUTO"
        CaptureRequest.CONTROL_AF_MODE_MACRO -> "MACRO"
        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> "CONTINUOUS_VIDEO"
        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> "CONTINUOUS_PICTURE"
        CaptureRequest.CONTROL_AF_MODE_EDOF -> "EDOF"
        else -> "MODE_$mode"
    }

    private fun drName(profile: Long): String = when (profile) {
        0x1L -> "SDR"
        0x2L -> "HLG10"
        0x4L -> "HDR10"
        0x8L -> "HDR10+"
        0x10L -> "DolbyVision_10b_HDR_REF"
        0x20L -> "DolbyVision_10b_HDR_OOTF"
        0x40L -> "DolbyVision_8b_HDR_REF"
        0x80L -> "DolbyVision_8b_HDR_OOTF"
        else -> "0x${java.lang.Long.toHexString(profile)}"
    }

    private fun findConcurrentPair(
        manager: CameraManager,
        back: LensCapabilities?,
        front: LensCapabilities?,
    ): Pair<String, String>? {
        if (Build.VERSION.SDK_INT < 30 || back == null || front == null) return null
        val sets = runCatching { manager.concurrentCameraIds }.getOrNull() ?: return null
        for (set in sets) {
            if (set.contains(back.id) && set.contains(front.id)) return back.id to front.id
        }
        return null
    }

    private data class EncoderCaps(val hevc: Boolean, val supports4k: Boolean, val supports4k60: Boolean, val supports1080p60: Boolean)

    private fun probeEncoders(): EncoderCaps {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        var hevc = false
        var uhd = false
        var uhd60 = false
        var hd60 = false
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            for (type in info.supportedTypes) {
                val isHevc = type.equals("video/hevc", true)
                val isAvc = type.equals("video/avc", true)
                if (!isHevc && !isAvc) continue
                val vc = runCatching { info.getCapabilitiesForType(type).videoCapabilities }.getOrNull() ?: continue
                if (vc.areSizeAndRateSupported(3840, 2160, 30.0)) { uhd = true; if (isHevc) hevc = true }
                if (vc.areSizeAndRateSupported(3840, 2160, 60.0)) { uhd60 = true; if (isHevc) hevc = true }
                if (vc.areSizeAndRateSupported(1920, 1080, 60.0)) hd60 = true
            }
        }
        return EncoderCaps(hevc, uhd, uhd60, hd60)
    }

    private fun streamFpsCaps(lens: LensCapabilities): FormatCapabilities {
        // A format is supported only if SOME output size large enough for the crop actually delivers the
        // target rate. Checking just the largest size (as before) falsely denied 1080p60 when the big
        // 4:3 buffer is 30fps but a 1920x1080 buffer runs at 60fps (P10). Never advertise a rate no
        // qualifying stream reaches — the capture session must genuinely deliver it, not just the encoder.
        fun anySizeFps(w: Int, h: Int, fps: Int): Boolean =
            lens.videoSizes.any { it.width >= w && it.height >= h && (lens.maxFpsBySize[it] ?: 0) >= fps }
        return FormatCapabilities(
            supports4k = anySizeFps(3840, 2160, 30),
            supports4k60 = anySizeFps(3840, 2160, 60),
            supports1080p60 = anySizeFps(1920, 1080, 60),
        )
    }

    /** Pick the camera stream size that feeds the GL pipeline for the chosen outputs. */
    fun chooseStreamSize(lens: LensCapabilities, need4k: Boolean, fps: Int): Size {
        val target = if (need4k) 3840 to 2880 else 1920 to 1440
        // The crop math assumes a landscape sensor buffer (width >= height). Prefer landscape
        // sizes so a device that also lists portrait orientations can't feed a rotated buffer.
        val landscape = lens.videoSizes.filter { it.width >= it.height }
        val pool = landscape.ifEmpty { lens.videoSizes }
        // Prefer a 4:3-ish stream big enough for full-height portrait + full-width landscape.
        val candidates = pool.filter { it.width >= target.first && it.height >= target.second }
        val byFps = candidates.filter { (lens.maxFpsBySize[it] ?: 30) >= fps }
        if (byFps.isNotEmpty()) return byFps.first()
        // Genuine high-FPS: if no 4:3 candidate reaches the target rate, fall back to a 16:9 stream that
        // does (e.g. 1920x1080@60) rather than silently recording 30fps from a 4:3@30 buffer. The crop
        // math still derives full-height portrait + full-width landscape from it.
        if (fps > 30) {
            val minW = if (need4k) 3840 else 1920
            val minH = if (need4k) 2160 else 1080
            val fpsCapable = pool.filter { it.width >= minW && it.height >= minH && (lens.maxFpsBySize[it] ?: 30) >= fps }
            if (fpsCapable.isNotEmpty()) return fpsCapable.first()
        }
        return (candidates.ifEmpty { pool }).firstOrNull() ?: Size(1920, 1080)
    }
}
