package com.twintake.camera.domain

/**
 * A developer-facing capability snapshot for ONE camera (pure, Android-free). The framework probe fills
 * this from Camera2 characteristics; it is rendered to a text report and a debug screen, NEVER shown in
 * the normal camera UI. Every field is a real probed value — nothing is invented.
 */
data class CameraDiagnostic(
    val id: String,
    val facing: String,                 // Back / Front / External
    val logicalMultiCamera: Boolean,
    val physicalIds: List<String>,
    val hardwareLevel: String,          // LEGACY / LIMITED / FULL / LEVEL_3 / EXTERNAL
    val sensorOrientation: Int,
    val activeArray: PhotoSize?,
    val pixelArray: PhotoSize?,
    val jpegSizes: List<PhotoSize>,
    val rawSupported: Boolean,
    val rawSizes: List<PhotoSize>,
    val heicSizes: List<PhotoSize>,
    val jpegRSizes: List<PhotoSize>,
    val heicSoftwareEncodable: Boolean,
    val dynamicRangeProfiles: List<String>,
    val manualSensor: Boolean,
    val manualPostProcessing: Boolean,
    val exposureRangeNs: LongRange?,
    val isoRange: IntRange?,
    val afModes: List<String>,
    val minFocusDistanceDiopters: Float,
    val flash: Boolean,
    val zoomRatioMin: Float?,
    val zoomRatioMax: Float?,
    val maxDigitalZoom: Float,
) {
    val maxJpeg: PhotoSize? get() = jpegSizes.maxByOrNull { it.pixels }
    val ultraHdrSupported: Boolean get() = jpegRSizes.isNotEmpty()
    val heicAvailable: Boolean get() = heicSizes.isNotEmpty() || heicSoftwareEncodable

    /** One-line format availability summary (independent per format). */
    fun formatSummary(): String {
        val raw = if (rawSupported && rawSizes.isNotEmpty()) "RAW✓" else "RAW✗"
        val heic = when {
            heicSizes.isNotEmpty() -> "HEIC✓(native)"
            heicSoftwareEncodable -> "HEIC✓(software)"
            else -> "HEIC✗"
        }
        val hdr = if (ultraHdrSupported) "UltraHDR✓" else "UltraHDR✗"
        return "$raw  $heic  $hdr"
    }
}

/** The full per-device diagnostic report. [toText] renders a developer-readable plain-text dump. */
data class CameraDiagnosticReport(
    val deviceModel: String,
    val androidSdk: Int,
    val hevcEncoderPresent: Boolean,
    val concurrentPairs: List<String>,
    val cameras: List<CameraDiagnostic>,
) {
    fun toText(): String = buildString {
        appendLine("TwinTake camera capability diagnostic")
        appendLine("Device: $deviceModel   Android SDK: $androidSdk")
        appendLine("HEVC encoder present: $hevcEncoderPresent")
        appendLine("Concurrent camera pairs: ${if (concurrentPairs.isEmpty()) "none" else concurrentPairs.joinToString()}")
        appendLine("Cameras: ${cameras.size}")
        appendLine("=".repeat(60))
        for (c in cameras) {
            appendLine("Camera ${c.id}  [${c.facing}]  ${c.formatSummary()}")
            appendLine("  Hardware level: ${c.hardwareLevel}")
            appendLine("  Logical multi-camera: ${c.logicalMultiCamera}${if (c.physicalIds.isNotEmpty()) "  physical=${c.physicalIds.joinToString()}" else ""}")
            appendLine("  Sensor orientation: ${c.sensorOrientation}°")
            appendLine("  Active array: ${c.activeArray.dims()}   Pixel array: ${c.pixelArray.dims()}")
            appendLine("  Max JPEG: ${c.maxJpeg.dimsMp()}")
            appendLine("  RAW supported: ${c.rawSupported}   RAW sizes: ${c.rawSizes.joinToString { it.dims() }.ifEmpty { "none" }}")
            appendLine("  JPEG sizes (${c.jpegSizes.size}): ${c.jpegSizes.take(8).joinToString { it.dims() }}${if (c.jpegSizes.size > 8) " …" else ""}")
            appendLine("  HEIC sizes: ${c.heicSizes.joinToString { it.dims() }.ifEmpty { "none" }}   software HEIF: ${c.heicSoftwareEncodable}")
            appendLine("  JPEG_R (Ultra HDR) sizes: ${c.jpegRSizes.joinToString { it.dims() }.ifEmpty { "none" }}")
            appendLine("  Dynamic-range profiles: ${c.dynamicRangeProfiles.ifEmpty { listOf("default SDR") }.joinToString()}")
            appendLine("  Manual sensor: ${c.manualSensor}   Manual post-processing: ${c.manualPostProcessing}")
            appendLine("  Exposure range (ns): ${c.exposureRangeNs?.let { "${it.first}..${it.last}" } ?: "n/a"}")
            appendLine("  ISO range: ${c.isoRange?.let { "${it.first}..${it.last}" } ?: "n/a"}")
            appendLine("  AF modes: ${c.afModes.ifEmpty { listOf("none") }.joinToString()}")
            appendLine("  Min focus distance: ${c.minFocusDistanceDiopters} diopters${if (c.minFocusDistanceDiopters == 0f) " (fixed focus)" else ""}")
            appendLine("  Flash: ${c.flash}")
            appendLine("  Zoom ratio range: ${if (c.zoomRatioMin != null && c.zoomRatioMax != null) "${c.zoomRatioMin}..${c.zoomRatioMax}" else "crop-region (max digital ${c.maxDigitalZoom}x)"}")
            appendLine("-".repeat(60))
        }
    }

    private fun PhotoSize?.dims(): String = this?.let { "${it.width}×${it.height}" } ?: "n/a"
    private fun PhotoSize?.dimsMp(): String = this?.let {
        val mp = kotlin.math.round(it.megapixels * 10f) / 10f
        "${it.width}×${it.height} ($mp MP)"
    } ?: "n/a"
}
