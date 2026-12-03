package com.twintake.camera.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import com.twintake.camera.domain.FileNaming
import com.twintake.camera.domain.PhotoCropGeometry
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoOutputPlan
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Turns ONE full-resolution captured frame into the planned aspect outputs. Pure framework processing,
 * run OFF the main thread. The source frame is decoded once and retained until every output is
 * generated; crops only remove pixels (never upscale). Intermediates are recycled promptly.
 *
 * Formats (Iteration 23):
 *  - JPEG: always available.
 *  - HEIC: genuine software HEIF via [HeifEncoder] (HeifWriter/HEVC). Falls back to JPEG (and renames the
 *    file) only if the encoder fails — never a renamed JPEG presented as HEIC.
 *  - Ultra HDR: the source is a native JPEG_R frame; on API 34+ the decoded Bitmap carries a gain map.
 *    `Bitmap.createBitmap` crops/rotates the gain map automatically and `Bitmap.compress(JPEG)` writes it
 *    back, so the gain map survives dual-aspect cropping. The pixel grade preserves the gain map too.
 *
 * Orientation: decode → EXIF → upright fallback → optional front mirror, all in upright space. Saved
 * EXIF orientation is 1 (already upright).
 */
object PhotoProcessor {

    private class Encoded(val bytes: ByteArray, val format: PhotoFormat)

    fun process(jpegBytes: ByteArray, config: PhotoConfig, plan: PhotoOutputPlan, tempDir: File): List<ProcessedPhoto> {
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: throw IllegalStateException("Couldn't decode the captured photo")
        var upright: Bitmap? = null
        try {
            upright = toUpright(decoded, jpegBytes, config)
            val region = PhotoCropGeometry.zoomedRegion(upright.width, upright.height, config.glScale, config.panX, config.panY)
            return processRegion(upright, region, config, plan, tempDir)
        } finally {
            upright?.let { if (it !== decoded) it.recycle() }
            decoded.recycle()
        }
    }

    /**
     * Crop→grade→encode a rectangular [region] of an already-upright [source] into the planned aspect outputs.
     * Shared by the single-frame path and the multi-frame enhancer (which passes its reconstructed region as
     * the full source with region = whole bitmap). Crops only remove pixels; the gain map survives on API 34+.
     */
    fun processRegion(source: Bitmap, region: com.twintake.camera.domain.PixelRect, config: PhotoConfig, plan: PhotoOutputPlan, tempDir: File): List<ProcessedPhoto> {
        val results = ArrayList<ProcessedPhoto>(plan.outputs.size)
        for (spec in plan.outputs) {
            val rect = PhotoCropGeometry.aspectCrop(region, spec.portrait)
            // createBitmap crops the gain map too on API 34+ (Ultra HDR preserved through the crop).
            val crop = Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
            try {
                val graded = encode(crop, config, plan.style, applyGrade = true, tempDir, spec.fileName)
                var original: ByteArray? = null
                var originalName: String? = null
                if (plan.keepOriginal && !plan.style.isNeutral) {
                    val orig = encode(crop, config, plan.style, applyGrade = false, tempDir, spec.fileName)
                    original = orig.bytes
                    originalName = FileNaming.originalFileName(renameForFormat(spec.fileName, orig.format))
                }
                val finalName = renameForFormat(spec.fileName, graded.format)
                results += ProcessedPhoto(spec.portrait, finalName, graded.bytes, crop.width, crop.height, original, originalName, graded.format)
            } finally {
                crop.recycle()
            }
        }
        return results
    }

    /** Decode + upright a captured JPEG into a Bitmap the caller owns (used by the burst enhancer). */
    fun decodeUpright(jpegBytes: ByteArray, config: PhotoConfig): Bitmap {
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: throw IllegalStateException("Couldn't decode the captured photo")
        val upright = toUpright(decoded, jpegBytes, config)
        if (upright !== decoded) decoded.recycle()
        return upright
    }

    /** Encode an upright region to JPEG bytes at the configured quality (for the kept original). */
    fun encodeRegionJpeg(region: Bitmap, config: PhotoConfig): ByteArray = compressJpeg(region, config.jpegQuality)

    /** Decode-space → upright: apply EXIF, then the aspect-based upright fallback, then front mirror. */
    private fun toUpright(decoded: Bitmap, jpegBytes: ByteArray, config: PhotoConfig): Bitmap {
        var current = decoded
        val exif = runCatching { ExifInterface(ByteArrayInputStream(jpegBytes)) }.getOrNull()
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ?: ExifInterface.ORIENTATION_NORMAL
        exifMatrix(orientation)?.let { current = transform(current, it, decoded) }
        val rot = PhotoCropGeometry.uprightRotation(current.width, current.height, config.captureSize.width, config.captureSize.height, config.uprightRotation)
        if (rot != 0) current = transform(current, Matrix().apply { postRotate(rot.toFloat()) }, decoded)
        if (config.front && config.mirrorFront) current = transform(current, Matrix().apply { postScale(-1f, 1f) }, decoded)
        return current
    }

    private fun transform(src: Bitmap, matrix: Matrix, decoded: Bitmap): Bitmap {
        // createBitmap(src,…,matrix) rotates/scales the attached gain map on API 34+ (Ultra HDR).
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (out !== src && src !== decoded) src.recycle()
        return out
    }

    private fun encode(crop: Bitmap, config: PhotoConfig, style: com.twintake.camera.domain.StyleGrade, applyGrade: Boolean, tempDir: File, baseName: String): Encoded {
        val wantHdr = config.format == PhotoFormat.ULTRA_HDR && Build.VERSION.SDK_INT >= 34
        var bitmap = crop
        var owned = false
        if (applyGrade && !style.isNeutral) {
            bitmap = crop.copy(Bitmap.Config.ARGB_8888, true)
            owned = true
            // Preserve the Ultra HDR gain map across the pixel grade (it lives alongside the base pixels).
            val gainmap = if (wantHdr) runCatching { crop.gainmap }.getOrNull() else null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            style.applyToPixels(pixels)
            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            if (gainmap != null) runCatching { bitmap.gainmap = gainmap }
        }
        try {
            if (config.format == PhotoFormat.HEIC) {
                val tmp = File(tempDir, "heic_$baseName")
                if (HeifEncoder.encode(bitmap, tmp.absolutePath, config.jpegQuality)) {
                    val bytes = tmp.readBytes()
                    runCatching { tmp.delete() }
                    if (bytes.isNotEmpty()) return Encoded(bytes, PhotoFormat.HEIC)
                }
                runCatching { tmp.delete() }
                // Honest fallback: real JPEG bytes, and the caller renames the file to .jpg.
                return Encoded(compressJpeg(bitmap, config.jpegQuality), PhotoFormat.JPEG)
            }
            // JPEG and Ultra HDR both compress to JPEG; on API 34+ compress writes the gain map back.
            return Encoded(compressJpeg(bitmap, config.jpegQuality), if (wantHdr) PhotoFormat.ULTRA_HDR else PhotoFormat.JPEG)
        } finally {
            if (owned) bitmap.recycle()
        }
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
        return out.toByteArray()
    }

    /** Align the file extension with the ACTUAL encoded format (e.g. HEIC→JPEG fallback). */
    private fun renameForFormat(name: String, format: PhotoFormat): String {
        val base = name.substringBeforeLast('.')
        return "$base.${format.ext}"
    }

    private fun exifMatrix(orientation: Int): Matrix? {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            else -> return null
        }
        return m
    }
}
