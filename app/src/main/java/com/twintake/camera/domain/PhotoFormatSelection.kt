package com.twintake.camera.domain

/** A real pixel size (pure mirror of android.util.Size so the domain stays Android-free + testable). */
data class PhotoSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height.toLong()
    val megapixels: Double get() = pixels / 1_000_000.0
    val aspect: Float get() = if (height == 0) 0f else width.toFloat() / height.toFloat()
}

/**
 * Probed PHOTO capabilities for one lens (pure). The framework probe maps Camera2 characteristics into
 * this; every offered option is gated on it so the UI never shows a format/size the phone can't deliver.
 */
data class PhotoCapabilities(
    val jpegSizes: List<PhotoSize> = emptyList(),   // advertised JPEG output sizes
    val rawSizes: List<PhotoSize> = emptyList(),
    val heicSizes: List<PhotoSize> = emptyList(),
    val jpegRSizes: List<PhotoSize> = emptyList(),   // Ultra HDR (API 34+)
    val hasRaw: Boolean = false,
    val hasFlash: Boolean = false,
    val supportsNightScene: Boolean = false,
    val supportsHdrScene: Boolean = false,
) {
    val maxJpeg: PhotoSize? get() = jpegSizes.maxByOrNull { it.pixels }
    val supportsHeic: Boolean get() = heicSizes.isNotEmpty()
    val supportsUltraHdr: Boolean get() = jpegRSizes.isNotEmpty()
}

/** A requested photo format/resolution resolved against real capabilities, with honest downgrade notes. */
data class ResolvedPhotoFormat(
    val captureSize: PhotoSize,
    val format: PhotoFormat,
    val rawEnabled: Boolean,
    val notes: List<String>,
)

/**
 * Resolves a photo request against probed capabilities. Never offers what the phone can't deliver:
 * unsupported formats fall back to JPEG with a plain-language reason; the resolution tier maps to a real
 * advertised JPEG size (largest within the tier's pixel budget, else the max). No fake megapixels.
 */
object PhotoFormatSelection {

    private const val MP12_BUDGET = 12_000_000L
    private const val MP8_BUDGET = 8_000_000L
    private const val UHD4K_BUDGET = 8_300_000L   // ~3840×2160

    fun resolve(
        resolution: PhotoResolution,
        format: PhotoFormat,
        raw: Boolean,
        caps: PhotoCapabilities,
        ultraHdrImplemented: Boolean = false,
        rawImplemented: Boolean = false,
    ): ResolvedPhotoFormat {
        val notes = mutableListOf<String>()
        val sizes = caps.jpegSizes.ifEmpty { listOf(PhotoSize(1920, 1080)) }
        val captureSize = pickSize(resolution, sizes)

        var resolvedFormat = format
        if (format == PhotoFormat.HEIC && !caps.supportsHeic) {
            resolvedFormat = PhotoFormat.JPEG
            notes += "HEIC isn't supported on this phone — saving JPEG."
        }
        if (format == PhotoFormat.ULTRA_HDR && !ultraHdrImplemented) {
            resolvedFormat = PhotoFormat.JPEG
            notes += "Ultra HDR capture isn't available in this build yet — saving JPEG."
        } else if (format == PhotoFormat.ULTRA_HDR && !caps.supportsUltraHdr) {
            resolvedFormat = PhotoFormat.JPEG
            notes += "Ultra HDR isn't supported on this phone — saving JPEG."
        }
        var rawEnabled = raw
        if (raw && !rawImplemented) {
            rawEnabled = false
            notes += "RAW capture isn't available in this build yet."
        } else if (raw && !caps.hasRaw) {
            rawEnabled = false
            notes += "RAW isn't supported on this camera."
        }
        return ResolvedPhotoFormat(captureSize, resolvedFormat, rawEnabled, notes)
    }

    /** Map a resolution tier to a real advertised size: largest within the budget, else the max. */
    fun pickSize(target: PhotoResolution, sizes: List<PhotoSize>): PhotoSize {
        val sorted = sizes.sortedByDescending { it.pixels }
        val max = sorted.first()
        val budget = when (target) {
            PhotoResolution.MAX -> return max
            PhotoResolution.MP12 -> MP12_BUDGET
            PhotoResolution.MP8 -> MP8_BUDGET
            PhotoResolution.UHD4K -> UHD4K_BUDGET
        }
        return sorted.firstOrNull { it.pixels <= budget } ?: max
    }

    /** Which photo options should be disabled (with a reason) given capabilities. */
    fun disabledOptions(caps: PhotoCapabilities, ultraHdrImplemented: Boolean = false, rawImplemented: Boolean = false): Map<String, String> = buildMap {
        if (!caps.supportsHeic) put("heic", "This phone's camera doesn't offer HEIC capture.")
        if (!ultraHdrImplemented) put("ultrahdr", "Ultra HDR capture isn't available in this build yet.")
        else if (!caps.supportsUltraHdr) put("ultrahdr", "Ultra HDR needs an Android 14+ phone that advertises a JPEG_R stream.")
        if (!rawImplemented) put("raw", "RAW capture isn't available in this build yet.")
        else if (!caps.hasRaw) put("raw", "This camera doesn't support RAW capture.")
        if (!caps.hasFlash) put("flash", "This camera has no flash.")
    }

    /** Real, labeled resolution choices for the picker (each shows actual dims + MP). */
    fun resolutionChoices(caps: PhotoCapabilities): List<Pair<PhotoResolution, PhotoSize>> {
        val sizes = caps.jpegSizes.ifEmpty { listOf(PhotoSize(1920, 1080)) }
        return PhotoResolution.entries.map { it to pickSize(it, sizes) }
    }
}
