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

/**
 * Turns ONE full-resolution JPEG into the planned aspect outputs. Pure framework processing, run OFF
 * the main thread by the capture engine. The source frame is decoded once and retained until every
 * output is generated; crops only remove pixels (never upscale). Every intermediate bitmap is recycled
 * promptly so peak memory stays bounded to roughly one full-res frame plus the current crop.
 *
 * Orientation: decode → apply EXIF → guarantee upright via [PhotoCropGeometry.uprightRotation] → optional
 * front mirror. Cropping then happens in upright space, so it is robust to how the HAL wrote orientation.
 * The saved EXIF orientation is 1 (already upright). Styles are applied with the exact GL grade math.
 */
object PhotoProcessor {

    fun process(jpegBytes: ByteArray, config: PhotoConfig, plan: PhotoOutputPlan): List<ProcessedPhoto> {
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: throw IllegalStateException("Couldn't decode the captured photo")
        var upright: Bitmap? = null
        try {
            upright = toUpright(decoded, jpegBytes, config)
            val w = upright.width
            val h = upright.height
            val region = PhotoCropGeometry.zoomedRegion(w, h, config.glScale, config.panX, config.panY)
            val results = ArrayList<ProcessedPhoto>(plan.outputs.size)
            for (spec in plan.outputs) {
                val rect = PhotoCropGeometry.aspectCrop(region, spec.portrait)
                var crop = Bitmap.createBitmap(upright, rect.left, rect.top, rect.width, rect.height)
                try {
                    val graded = encode(crop, config, plan.style, applyGrade = true)
                    var original: ByteArray? = null
                    var originalName: String? = null
                    if (plan.keepOriginal && !plan.style.isNeutral) {
                        original = encode(crop, config, plan.style, applyGrade = false)
                        originalName = FileNaming.originalFileName(spec.fileName)
                    }
                    results += ProcessedPhoto(spec.portrait, spec.fileName, graded, crop.width, crop.height, original, originalName)
                } finally {
                    crop.recycle()
                }
            }
            return results
        } finally {
            upright?.let { if (it !== decoded) it.recycle() }
            decoded.recycle()
        }
    }

    /** Decode-space → upright: apply EXIF, then the aspect-based upright fallback, then front mirror. */
    private fun toUpright(decoded: Bitmap, jpegBytes: ByteArray, config: PhotoConfig): Bitmap {
        var current = decoded
        // 1) Apply any EXIF orientation the HAL wrote (rotates pixels into the intended display space).
        val exif = runCatching { ExifInterface(ByteArrayInputStream(jpegBytes)) }.getOrNull()
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ?: ExifInterface.ORIENTATION_NORMAL
        val exifMatrix = exifMatrix(orientation)
        if (exifMatrix != null) current = transform(current, exifMatrix, decoded)
        // 2) Guarantee upright relative to gravity (handles HALs that left sensor pixels with no EXIF).
        val rot = PhotoCropGeometry.uprightRotation(current.width, current.height, config.captureSize.width, config.captureSize.height, config.uprightRotation)
        if (rot != 0) {
            val m = Matrix().apply { postRotate(rot.toFloat()) }
            current = transform(current, m, decoded)
        }
        // 3) Front mirror to match the (mirrored) preview, when enabled.
        if (config.front && config.mirrorFront) {
            val m = Matrix().apply { postScale(-1f, 1f) }
            current = transform(current, m, decoded)
        }
        return current
    }

    /** Create a transformed bitmap, recycling the previous one unless it is the original decoded frame. */
    private fun transform(src: Bitmap, matrix: Matrix, decoded: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (out !== src && src !== decoded) src.recycle()
        return out
    }

    private fun encode(crop: Bitmap, config: PhotoConfig, style: com.twintake.camera.domain.StyleGrade, applyGrade: Boolean): ByteArray {
        var bitmap = crop
        var owned = false
        if (applyGrade && !style.isNeutral) {
            // Grade a mutable copy so the un-graded original (if requested) stays intact.
            bitmap = crop.copy(Bitmap.Config.ARGB_8888, true)
            owned = true
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            style.applyToPixels(pixels)
            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
        try {
            val out = ByteArrayOutputStream()
            // HEIC CompressFormat exists on API 30+; resolve by name so this compiles against any SDK
            // stub and uses the real constant on device. JPEG is the always-available default.
            val format = if (config.format == PhotoFormat.HEIC && Build.VERSION.SDK_INT >= 30) {
                runCatching { Bitmap.CompressFormat.valueOf("HEIC") }.getOrDefault(Bitmap.CompressFormat.JPEG)
            } else {
                Bitmap.CompressFormat.JPEG
            }
            bitmap.compress(format, config.jpegQuality.coerceIn(1, 100), out)
            return out.toByteArray()
        } finally {
            if (owned) bitmap.recycle()
        }
    }

    /** Matrix that corrects raw pixels for an EXIF orientation tag (1..8). Null for normal/unknown. */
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
