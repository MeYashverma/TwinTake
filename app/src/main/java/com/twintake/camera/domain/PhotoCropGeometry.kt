package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Integer pixel rectangle on a decoded bitmap. Half-open: [left,right) × [top,bottom). */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * Bitmap-side crop math for PHOTO mode, working in UPRIGHT (display) space.
 *
 * Why upright space: JPEG_ORIENTATION is unreliable across HALs (some rotate pixels, some only write
 * EXIF, some do neither). The processor decodes the JPEG, applies EXIF, then uses [uprightRotation] to
 * guarantee the bitmap is upright relative to gravity. Cropping in upright space is then orientation-
 * independent and matches the spec directly: the 9:16 portrait keeps the FULL upright height and crops
 * the sides; the 16:9 landscape keeps the FULL upright width and crops top/bottom. Both are independent
 * crops of the SAME frame — never a crop of the other.
 *
 * Zoom parity: the GL preview renders the full upright frame, applies digital zoom as a center scale
 * (glScale = 1/digital), then clips to the window aspect. [zoomedRegion] + [aspectCrop] reproduce that
 * exactly (both center-symmetric). Hand-checked: 3024×4032 upright at 2× → 1134×2016 portrait.
 */
object PhotoCropGeometry {

    /** Generic normalized-rect → pixel-rect mapping (round/clamp, ≥1px, no overflow). */
    fun pixelRect(norm: CropGeometry.Rect, bmpW: Int, bmpH: Int): PixelRect {
        if (bmpW <= 0 || bmpH <= 0) return PixelRect(0, 0, max(1, bmpW), max(1, bmpH))
        val l = (norm.left * bmpW).roundToInt().coerceIn(0, bmpW - 1)
        val t = (norm.top * bmpH).roundToInt().coerceIn(0, bmpH - 1)
        val r = (norm.right * bmpW).roundToInt().coerceIn(l + 1, bmpW)
        val b = (norm.bottom * bmpH).roundToInt().coerceIn(t + 1, bmpH)
        return PixelRect(l, t, r, b)
    }

    /** Output dimensions after a rotation (90/270 swap the axes). */
    fun rotatedSize(w: Int, h: Int, rotationDeg: Int): Pair<Int, Int> {
        val swap = ((rotationDeg % 360) / 90) % 2 == 1
        return if (swap) h to w else w to h
    }

    /**
     * The digital-zoom (+ optional pan) region of an upright [w]×[h] frame. [glScale] = 1/digital
     * (≤1 shrinks = zoom in). [panX]/[panY] are upright-normalized offsets (0 = center). Clamped so the
     * region never leaves the frame. EIS warp is a video-only effect, intentionally not applied here.
     */
    fun zoomedRegion(w: Int, h: Int, glScale: Float, panX: Float = 0f, panY: Float = 0f): PixelRect {
        if (w <= 0 || h <= 0) return PixelRect(0, 0, max(1, w), max(1, h))
        val s = glScale.coerceIn(0.01f, 1f)
        val cw = (w * s).roundToInt().coerceIn(1, w)
        val ch = (h * s).roundToInt().coerceIn(1, h)
        val cx = w / 2f + panX * w
        val cy = h / 2f + panY * h
        val l = (cx - cw / 2f).roundToInt().coerceIn(0, w - cw)
        val t = (cy - ch / 2f).roundToInt().coerceIn(0, h - ch)
        return PixelRect(l, t, l + cw, t + ch)
    }

    /**
     * Center-crop [region] to the target aspect: portrait (9:16) keeps full height and crops the sides;
     * landscape (16:9) keeps full width and crops top/bottom. Never upscales; never distorts.
     */
    fun aspectCrop(region: PixelRect, portrait: Boolean): PixelRect {
        val rw = region.width
        val rh = region.height
        return if (portrait) {
            val cw = min(rw, (rh * 9f / 16f).roundToInt()).coerceAtLeast(1)
            val l = region.left + (rw - cw) / 2
            PixelRect(l, region.top, l + cw, region.bottom)
        } else {
            val ch = min(rh, (rw * 9f / 16f).roundToInt()).coerceAtLeast(1)
            val t = region.top + (rh - ch) / 2
            PixelRect(region.left, t, region.right, t + ch)
        }
    }

    /**
     * Decide the rotation that makes a decoded (EXIF-applied) bitmap upright. If its aspect already
     * matches the expected upright aspect, the HAL honored orientation → no extra rotation. Otherwise
     * (e.g. the HAL left sensor-landscape pixels with no EXIF) rotate by [desiredRot]
     * (CropGeometry.outputRotation). The aspect test distinguishes upright-portrait (0.75) from
     * sensor-landscape (1.33) on a 4:3 sensor; when the device is landscape both are 1.33 and the sensor
     * frame is already upright, so 0 is correct there too.
     */
    fun uprightRotation(bmpW: Int, bmpH: Int, captureW: Int, captureH: Int, desiredRot: Int): Int {
        if (bmpW <= 0 || bmpH <= 0 || captureW <= 0 || captureH <= 0) return 0
        val (upW, upH) = rotatedSize(captureW, captureH, desiredRot)
        val expected = upW.toFloat() / upH
        val actual = bmpW.toFloat() / bmpH
        return if (abs(actual - expected) < 0.02f) 0 else norm(desiredRot)
    }

    /** Upright capture dimensions for a sensor-oriented capture size + upright rotation. */
    fun uprightCaptureSize(captureW: Int, captureH: Int, rotationDeg: Int): Pair<Int, Int> =
        rotatedSize(captureW, captureH, rotationDeg)

    /**
     * Real upright output pixel dimensions for one aspect at a given sensor capture size + rotation,
     * WITHOUT decoding — used by the UI to show honest dimensions + megapixels. [glScale] = digital zoom.
     */
    fun outputDims(
        captureW: Int, captureH: Int, portrait: Boolean, rotationDeg: Int, glScale: Float = 1f,
    ): Pair<Int, Int> {
        val (uw, uh) = uprightCaptureSize(captureW, captureH, rotationDeg)
        val region = zoomedRegion(uw, uh, glScale)
        val crop = aspectCrop(region, portrait)
        return crop.width to crop.height
    }

    /** Megapixels from real dimensions only. */
    fun megapixels(w: Int, h: Int): Double = (w.toLong() * h.toLong()) / 1_000_000.0

    /** Compact "W×H · NN.N MP" label for the resolution picker / review. */
    fun sizeLabel(w: Int, h: Int): String = "${w}×${h} · ${formatMp(megapixels(w, h))} MP"

    fun formatMp(mp: Double): String {
        val rounded = (mp * 10).roundToInt() / 10.0
        return if (rounded == rounded.toLong().toDouble()) "${rounded.toLong()}" else "$rounded"
    }

    private fun norm(deg: Int): Int = ((deg % 360) + 360) % 360
}
