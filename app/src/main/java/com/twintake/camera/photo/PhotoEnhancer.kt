package com.twintake.camera.photo

import android.graphics.Bitmap
import com.twintake.camera.domain.EnhanceMode
import com.twintake.camera.domain.PixelRect
import com.twintake.camera.domain.MultiFrameSR
import com.twintake.camera.domain.PhotoCropGeometry
import com.twintake.camera.domain.PhotoOutputPlan
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Multi-frame photo enhancement (Iteration 25, Priority 3) — the framework layer over the proven
 * [MultiFrameSR] core. Given a short burst of the SAME scene captured back-to-back, it:
 *   1. decodes + uprights + zoom-crops every frame into a bounded working region,
 *   2. picks the sharpest base, aligns the others to it (integer + subpixel, on a half-res proxy for speed),
 *   3. estimates scene motion from alignment residuals and DECLINES if too high (keeps the original),
 *   4. reconstructs a 2× super-resolved luma grid from the subpixel-offset samples (real measured detail,
 *      never invented texture), transfers it onto the base colour, and applies a restrained unsharp mask,
 *   5. encodes the enhanced outputs through the SAME crop→grade→encode path as a normal photo, and keeps
 *      the full-resolution un-enhanced original alongside.
 *
 * Honest by construction: every output sample comes from a measured input sample; where no measurement lands
 * the base is interpolated (not hallucinated). It is cancellable, runs off the main thread, bounds memory
 * (working crop ≤ [WORK_MAX]px, ≤ [MAX_WORK_FRAMES] frames), and returns null on any failure so the caller
 * falls back to the ordinary single-frame result. Behaviour/quality on the CPH2731 is [needs device].
 */
object PhotoEnhancer {

    /** Working-crop long-edge budget. High-zoom crops are naturally small; this bounds memory/latency. */
    const val WORK_MAX = 1200
    /** Hard cap on frames used in the merge (memory independent of the captured burst length). */
    const val MAX_WORK_FRAMES = 8
    /** SR output scale. */
    const val SR_SCALE = 2
    /** Alignment residual (mean |diff|, 0..255) above which a frame counts as "moved". */
    private const val RESIDUAL_MAX = 14f
    /** Robustness sigma for SR (wide enough to accept beneficial subpixel/edge differences). */
    private const val SR_SIGMA = 25f

    /**
     * Attempt enhancement. Returns the enhanced outputs (each carrying the un-enhanced original bytes) or
     * null to signal "use the ordinary single-frame result". [baseJpeg] is the burst's base frame bytes (used
     * for the full-resolution original). [isCancelled] is polled between stages for safe cancellation.
     */
    fun enhance(
        burst: List<ByteArray>,
        baseJpeg: ByteArray,
        config: PhotoConfig,
        plan: PhotoOutputPlan,
        tempDir: java.io.File,
        zoom: Float,
        isCancelled: () -> Boolean,
    ): List<ProcessedPhoto>? {
        if (burst.size < EnhanceMode.MIN_FRAMES) return null
        val work = ArrayList<Bitmap>()
        var enhanced: Bitmap? = null
        try {
            val frames = burst.take(MAX_WORK_FRAMES)
            for (bytes in frames) {
                if (isCancelled()) return null
                val up = PhotoProcessor.decodeUpright(bytes, config)
                val region = PhotoCropGeometry.zoomedRegion(up.width, up.height, config.glScale, config.panX, config.panY)
                var crop = Bitmap.createBitmap(up, region.left, region.top, region.width, region.height)
                if (crop !== up) up.recycle()
                crop = bound(crop)
                work += crop
            }
            val w = work[0].width; val h = work[0].height
            if (w < 8 || h < 8 || work.any { it.width != w || it.height != h }) return null

            val lumas = ArrayList<FloatArray>(work.size)
            for (b in work) lumas += toLuma(b)
            val baseIdx = MultiFrameSR.bestBaseFrame(lumas, w, h)
            val base = lumas[baseIdx]

            // Align on a half-resolution proxy (4× faster SAD), then scale offsets back to working res.
            val hw = max(8, w / 2); val hh = max(8, h / 2)
            val baseHalf = downscaleLuma(base, w, h, hw, hh)
            val ordered = ArrayList<FloatArray>(); ordered += base
            val offsets = ArrayList<FloatArray>(); offsets += floatArrayOf(0f, 0f)
            val residuals = ArrayList<Float>()
            for (i in lumas.indices) {
                if (i == baseIdx) continue
                if (isCancelled()) return null
                val half = downscaleLuma(lumas[i], w, h, hw, hh)
                val off = MultiFrameSR.alignSubpixel(baseHalf, half, hw, hh, maxShift = 6)
                val fdx = off[0] * 2f; val fdy = off[1] * 2f
                ordered += lumas[i]
                offsets += floatArrayOf(fdx, fdy)
                residuals += residual(base, lumas[i], w, h, fdx, fdy)
            }
            val motion = MultiFrameSR.motionEstimate(residuals, RESIDUAL_MAX)
            if (!EnhanceMode.shouldEnhance(config.enhance, zoom, ordered.size, motion)) return null

            if (isCancelled()) return null
            val srLuma = MultiFrameSR.reconstruct(ordered, offsets, w, h, SR_SCALE, SR_SIGMA)
            enhanced = applyLuma(work[baseIdx], srLuma, w, h, SR_SCALE)
            unsharp(enhanced)

            // Enhanced outputs through the normal path (region = whole enhanced bitmap).
            val ow = enhanced.width; val oh = enhanced.height
            val enhancedOutputs = PhotoProcessor.processRegion(enhanced, PixelRect(0, 0, ow, oh), config, plan, tempDir)

            // Full-resolution un-enhanced original from the base frame (never downscaled).
            val originalOutputs = PhotoProcessor.process(baseJpeg, config, plan, tempDir)
            val byPortrait = originalOutputs.associateBy { it.portrait }
            return enhancedOutputs.map { e ->
                val orig = byPortrait[e.portrait]
                if (orig != null) e.copy(originalBytes = orig.bytes, originalFileName = com.twintake.camera.domain.FileNaming.originalFileName(e.fileName))
                else e
            }
        } catch (e: Exception) {
            return null
        } finally {
            for (b in work) runCatching { b.recycle() }
            enhanced?.let { runCatching { it.recycle() } }
        }
    }

    /** Downscale a crop so its long edge ≤ WORK_MAX (keeps aspect). Returns the same bitmap if already small. */
    private fun bound(src: Bitmap): Bitmap {
        val long = max(src.width, src.height)
        if (long <= WORK_MAX) return src
        val s = WORK_MAX.toFloat() / long
        val nw = max(8, (src.width * s).roundToInt()); val nh = max(8, (src.height * s).roundToInt())
        val out = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (out !== src) src.recycle()
        return out
    }

    /** Rec.601 luma plane (0..255) from an ARGB bitmap. */
    private fun toLuma(b: Bitmap): FloatArray {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val out = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val bl = c and 0xFF
            out[i] = 0.299f * r + 0.587f * g + 0.114f * bl
        }
        return out
    }

    /** Box-downscale a luma plane by averaging 2×2 blocks (used for the alignment proxy). */
    private fun downscaleLuma(src: FloatArray, w: Int, h: Int, dw: Int, dh: Int): FloatArray {
        val out = FloatArray(dw * dh)
        val sx = w.toFloat() / dw; val sy = h.toFloat() / dh
        for (y in 0 until dh) for (x in 0 until dw) {
            out[y * dw + x] = MultiFrameSR.sampleBilinear(src, w, h, x * sx, y * sy)
        }
        return out
    }

    /** Mean absolute difference between base and a shifted candidate over the valid overlap. */
    private fun residual(base: FloatArray, cand: FloatArray, w: Int, h: Int, dx: Float, dy: Float): Float {
        var acc = 0.0; var n = 0
        val step = 2
        for (y in 0 until h step step) for (x in 0 until w step step) {
            val v = MultiFrameSR.sampleBilinear(cand, w, h, x + dx, y + dy)
            acc += abs(base[y * w + x] - v); n++
        }
        return if (n > 0) (acc / n).toFloat() else 0f
    }

    /**
     * Transfer the super-resolved luma onto the base colour. For each output pixel, sample the base RGB
     * bilinearly, then scale its channels by (enhancedY / baseY) so hue/saturation are preserved and only
     * luminance detail changes. The scale is clamped to avoid amplifying near-black noise.
     */
    private fun applyLuma(baseColor: Bitmap, srLuma: FloatArray, w: Int, h: Int, scale: Int): Bitmap {
        val ow = w * scale; val oh = h * scale
        val px = IntArray(w * h)
        baseColor.getPixels(px, 0, w, 0, 0, w, h)
        val rP = FloatArray(w * h); val gP = FloatArray(w * h); val bP = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]; rP[i] = ((c shr 16) and 0xFF).toFloat(); gP[i] = ((c shr 8) and 0xFF).toFloat(); bP[i] = (c and 0xFF).toFloat()
        }
        val out = IntArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) {
            val bx = x.toFloat() / scale; val by = y.toFloat() / scale
            val r = MultiFrameSR.sampleBilinear(rP, w, h, bx, by)
            val g = MultiFrameSR.sampleBilinear(gP, w, h, bx, by)
            val b = MultiFrameSR.sampleBilinear(bP, w, h, bx, by)
            val baseY = 0.299f * r + 0.587f * g + 0.114f * b
            val targetY = srLuma[y * ow + x]
            val ratio = if (baseY > 4f) (targetY / baseY).coerceIn(0f, 4f) else 1f
            val ri = (r * ratio).roundToInt().coerceIn(0, 255)
            val gi = (g * ratio).roundToInt().coerceIn(0, 255)
            val bi = (b * ratio).roundToInt().coerceIn(0, 255)
            out[y * ow + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888)
    }

    /** Restrained unsharp mask (amount 0.35, 3×3) — sharpening, clearly distinct from the SR step. */
    private fun unsharp(b: Bitmap) {
        val w = b.width; val h = b.height
        if (w < 3 || h < 3) return
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val src = px.copyOf()
        val amount = 0.35f
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val c = src[i]
            var rr = 0; var gg = 0; var bb = 0
            for (ch in 0..2) {
                val shift = 16 - ch * 8
                val centre = (c shr shift) and 0xFF
                val blur = (
                    ((src[i - 1] shr shift) and 0xFF) + ((src[i + 1] shr shift) and 0xFF) +
                    ((src[i - w] shr shift) and 0xFF) + ((src[i + w] shr shift) and 0xFF) + centre
                ) / 5
                val v = (centre + amount * (centre - blur)).roundToInt().coerceIn(0, 255)
                when (ch) { 0 -> rr = v; 1 -> gg = v; 2 -> bb = v }
            }
            px[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }
}
