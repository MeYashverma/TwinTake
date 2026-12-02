package com.twintake.camera.domain

/**
 * Real metadata for one saved photo, shown in the reviewer. Every field is read back from the captured
 * image (CaptureResult / ExifInterface) — nothing is invented. A null means "not reported by the device"
 * and renders as an em dash, never a fabricated value.
 */
data class PhotoMetadata(
    val widthPx: Int,
    val heightPx: Int,
    val fileSizeBytes: Long,
    val cameraLabel: String? = null,
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val evCompensation: Float? = null,
    val timestampMillis: Long? = null,
    val orientation: Int? = null,
) {
    val megapixels: Double get() = PhotoCropGeometry.megapixels(widthPx, heightPx)
    val sizeLabel: String get() = PhotoCropGeometry.sizeLabel(widthPx, heightPx)
    val isoLabel: String get() = iso?.let { "ISO $it" } ?: UNKNOWN
    val shutterLabel: String get() = shutterNs?.let { ManualMapping.formatShutter(it) } ?: UNKNOWN
    val apertureLabel: String get() = aperture?.let { "f/${trim(it)}" } ?: UNKNOWN
    val focalLabel: String get() = focalLengthMm?.let { "${trim(it)} mm" } ?: UNKNOWN
    val evLabel: String get() = evCompensation?.let { ManualMapping.formatEv(it) + " EV" } ?: UNKNOWN
    val fileSizeLabel: String get() = formatBytes(fileSizeBytes)

    companion object {
        const val UNKNOWN = "—"

        private fun trim(v: Float): String =
            if (v == v.toInt().toFloat()) v.toInt().toString() else String.format("%.1f", v)

        /** Human-readable file size (B/KB/MB), honest binary-free decimal units. */
        fun formatBytes(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${trim1(bytes / 1024.0)} KB"
            else -> "${trim1(bytes / (1024.0 * 1024.0))} MB"
        }

        private fun trim1(v: Double): String {
            val r = (v * 10).toLong() / 10.0
            return if (r == r.toLong().toDouble()) "${r.toLong()}" else "$r"
        }
    }
}
