package com.twintake.camera.photo

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import com.twintake.camera.domain.PhotoMetadata
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Reads REAL metadata back from a saved photo for the reviewer. Values come from the file's EXIF
 * (written from the CaptureResult at save time); anything the device didn't report stays null and the
 * UI shows an em dash — never a fabricated number.
 */
object PhotoMetadataReader {

    fun read(
        context: Context,
        uri: String?,
        path: String?,
        widthPx: Int,
        heightPx: Int,
        sizeBytes: Long,
        cameraLabel: String?,
    ): PhotoMetadata {
        val exif = runCatching {
            when {
                uri != null -> context.contentResolver.openInputStream(Uri.parse(uri))?.use { ExifInterface(it) }
                path != null -> ExifInterface(path)
                else -> null
            }
        }.getOrNull()

        val iso = exif?.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, -1)?.takeIf { it > 0 }
        val shutterNs = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
            ?.takeIf { it > 0 }?.let { (it * 1_000_000_000.0).toLong() }
        val aperture = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)?.takeIf { it > 0 }?.toFloat()
        val focal = exif?.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)?.takeIf { it > 0 }?.toFloat()
        val ev = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN)?.takeIf { !it.isNaN() }?.toFloat()
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)?.takeIf { it > 0 }
        val datetime = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
        val ts = parseExifDatetime(datetime)

        return PhotoMetadata(
            widthPx = widthPx, heightPx = heightPx, fileSizeBytes = sizeBytes,
            cameraLabel = cameraLabel, iso = iso, shutterNs = shutterNs, aperture = aperture,
            focalLengthMm = focal, evCompensation = ev, timestampMillis = ts, orientation = orientation,
        )
    }

    private fun parseExifDatetime(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
            fmt.parse(raw)?.time
        }.getOrNull()
    }
}
