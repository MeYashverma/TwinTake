package com.twintake.camera.photo

import android.content.Context
import android.media.ExifInterface
import android.os.Build
import com.twintake.camera.data.PhotoRepository
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoOutputPlan
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves processed photo outputs (and the optional RAW DNG) with REAL EXIF metadata. Each output is
 * written to a temp file, EXIF-tagged from the [CaptureMeta] (orientation = 1, already upright), then
 * persisted via [PhotoRepository]. Temp files are always removed. On any failure the partial gallery
 * item is deleted by the repository, so no corrupt/incomplete file is left behind.
 */
class PhotoOutputGenerator(
    private val context: Context,
    private val repository: PhotoRepository,
) {

    fun save(
        processed: List<ProcessedPhoto>,
        rawFile: File?,
        meta: CaptureMeta,
        plan: PhotoOutputPlan,
        config: PhotoConfig,
        saveToGallery: Boolean,
    ): PhotoCaptureResult {
        val refs = ArrayList<PhotoFileRef>(processed.size)
        val tempDir = File(context.cacheDir, "photo").apply { mkdirs() }
        var error: String? = null
        try {
            for (p in processed) {
                // Use the ACTUAL encoded format for the MIME (honest HEIC→JPEG fallback keeps them in sync).
                val ref = saveOne(p.bytes, p.fileName, p.widthPx, p.heightPx, p.portrait, p.format, meta, plan.project, saveToGallery, tempDir)
                if (ref != null) refs += ref else { error = "Couldn't save ${p.fileName}"; break }
                if (p.originalBytes != null && p.originalFileName != null) {
                    saveOne(p.originalBytes, p.originalFileName, p.widthPx, p.heightPx, p.portrait, p.format, meta, plan.project, saveToGallery, tempDir)
                }
            }
            var rawRef: PhotoFileRef? = null
            if (rawFile != null && rawFile.exists() && error == null) {
                rawRef = repository.saveFromFile(rawFile, plan.project, rawFile.name, "image/x-adobe-dng", true, rawFile.length().toInt(), 0, saveToGallery)
            }
            val success = error == null && refs.isNotEmpty()
            return PhotoCaptureResult(success, plan.project, plan.takeNumber, refs, rawRef, error)
        } finally {
            runCatching { tempDir.listFiles()?.forEach { it.delete() } }
            runCatching { rawFile?.delete() }
        }
    }

    private fun saveOne(
        bytes: ByteArray, name: String, w: Int, h: Int, portrait: Boolean, format: PhotoFormat,
        meta: CaptureMeta, project: String, saveToGallery: Boolean, tempDir: File,
    ): PhotoFileRef? {
        val temp = File(tempDir, name)
        return try {
            temp.writeBytes(bytes)
            writeExif(temp, w, h, meta)
            val mime = if (format == PhotoFormat.HEIC) "image/heic" else "image/jpeg"
            repository.saveFromFile(temp, project, name, mime, portrait, w, h, saveToGallery)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { temp.delete() }
        }
    }

    private fun writeExif(file: File, w: Int, h: Int, meta: CaptureMeta) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, w.toString())
            exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, h.toString())
            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            meta.iso?.let { exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, it.toString()) }
            meta.shutterNs?.let { exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, (it / 1_000_000_000.0).toString()) }
            meta.aperture?.let { exif.setAttribute(ExifInterface.TAG_F_NUMBER, it.toString()) }
            meta.focalLengthMm?.let { exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, it.toString()) }
            meta.evStops?.let { exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, it.toString()) }
            val stamp = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(meta.timestampMillis))
            exif.setAttribute(ExifInterface.TAG_DATETIME, stamp)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp)
            exif.saveAttributes()
        }
    }
}
