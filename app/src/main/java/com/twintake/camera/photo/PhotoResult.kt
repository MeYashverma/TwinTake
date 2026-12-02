package com.twintake.camera.photo

/** A reference to one saved photo file (MediaStore uri or app-private path) with real dimensions. */
data class PhotoFileRef(
    val uri: String?,
    val path: String?,
    val name: String,
    val portrait: Boolean,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Long,
)

/**
 * The outcome of one shutter press. Both aspect files derive from the SAME captured frame; [rawFile] is
 * the optional full-frame DNG. On failure no partial files are left (the repository finalizes/deletes).
 */
data class PhotoCaptureResult(
    val success: Boolean,
    val project: String,
    val takeNumber: Int,
    val files: List<PhotoFileRef>,
    val rawFile: PhotoFileRef? = null,
    val error: String? = null,
) {
    val portrait: PhotoFileRef? get() = files.firstOrNull { it.portrait }
    val landscape: PhotoFileRef? get() = files.firstOrNull { !it.portrait }
}

/**
 * Real exposure metadata extracted from the TotalCaptureResult at capture time. Written into each saved
 * photo's EXIF so the reviewer can read it back. Null = the device didn't report it (never invented).
 */
data class CaptureMeta(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val evStops: Float? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
)

/** A processed (cropped, oriented, graded, encoded) output ready to save. */
data class ProcessedPhoto(
    val portrait: Boolean,
    val fileName: String,
    val bytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    /** Un-graded original bytes when a style is applied and originals are kept; null otherwise. */
    val originalBytes: ByteArray? = null,
    val originalFileName: String? = null,
    /** The ACTUAL encoded format (may differ from the request on an honest HEIC→JPEG fallback). */
    val format: com.twintake.camera.domain.PhotoFormat = com.twintake.camera.domain.PhotoFormat.JPEG,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}
