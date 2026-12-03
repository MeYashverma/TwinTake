package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Classical multi-frame super-resolution / denoise core (Iteration 25, Priority 3).
 *
 * This is the honest computational-photography path studied in docs/ITER25-RESEARCH.md: Google's Handheld
 * Multi-Frame Super-Resolution (Wronski et al., 2019) and Pixel Super Res Zoom recover REAL detail by aligning
 * a burst of slightly-offset frames (natural hand tremor supplies subpixel shifts) and merging them with a
 * robustness model that rejects misalignment / local motion (anti-ghosting). It does NOT invent textures the
 * way a single-image neural SR model can — every output sample comes from a measured input sample.
 *
 * Pure, allocation-light, unit-tested. Operates on grayscale luma planes (the framework converts Bitmap↔luma
 * and applies the same alignment to chroma). The pieces here are the provable heart:
 *  - [sharpness]: Laplacian variance, to pick the sharpest base frame and reject blur.
 *  - [alignInteger] / [alignSubpixel]: register a frame to the base by translation (SAD search + parabola fit).
 *  - [robustWeight]: a Gaussian M-estimator weight that merges small (noise/aliasing) differences and rejects
 *    large ones (motion/occlusion), preventing ghosting.
 *  - [mergeAligned]: robust weighted average of aligned frames → ~sqrt(N) noise reduction, no ghosts.
 *
 * The actual subpixel-grid reconstruction (splatting shifted samples onto a higher-resolution grid) and the
 * Camera2 burst capture live in the framework layer and are [needs device]; this core is verified off-device.
 */
object MultiFrameSR {

    /** Laplacian (4-neighbour) variance — a focus/blur score. Higher = sharper. Edges are ignored. */
    fun sharpness(gray: FloatArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0; var sumSq = 0.0; var n = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val lap = 4f * gray[i] - gray[i - 1] - gray[i + 1] - gray[i - w] - gray[i + w]
                sum += lap; sumSq += lap.toDouble() * lap; n++
            }
        }
        if (n == 0) return 0f
        val mean = sum / n
        return (sumSq / n - mean * mean).toFloat().coerceAtLeast(0f)
    }

    /** Index of the sharpest frame (the base/reference for alignment). */
    fun bestBaseFrame(frames: List<FloatArray>, w: Int, h: Int): Int {
        var best = 0; var bestScore = -1f
        for (i in frames.indices) {
            val s = sharpness(frames[i], w, h)
            if (s > bestScore) { bestScore = s; best = i }
        }
        return best
    }

    /** Sum of absolute differences of [cand] shifted by (dx,dy) vs [ref], over the valid overlap. */
    private fun sad(ref: FloatArray, cand: FloatArray, w: Int, h: Int, dx: Int, dy: Int): Double {
        var acc = 0.0; var n = 0
        val x0 = maxOf(0, -dx); val x1 = minOf(w, w - dx)
        val y0 = maxOf(0, -dy); val y1 = minOf(h, h - dy)
        for (y in y0 until y1) {
            val rr = y * w; val cr = (y + dy) * w
            for (x in x0 until x1) {
                acc += abs(ref[rr + x] - cand[cr + x + dx]); n++
            }
        }
        return if (n > 0) acc / n else Double.MAX_VALUE
    }

    /**
     * Integer translation (dx,dy) that best aligns [cand] onto [ref] (minimizing mean SAD) within
     * ±[maxShift]. The shift is what you ADD to a cand coordinate to land on the ref coordinate.
     */
    fun alignInteger(ref: FloatArray, cand: FloatArray, w: Int, h: Int, maxShift: Int): IntArray {
        var bestDx = 0; var bestDy = 0; var best = Double.MAX_VALUE
        for (dy in -maxShift..maxShift) for (dx in -maxShift..maxShift) {
            val s = sad(ref, cand, w, h, dx, dy)
            if (s < best) { best = s; bestDx = dx; bestDy = dy }
        }
        return intArrayOf(bestDx, bestDy)
    }

    /** Parabola vertex offset from three equally-spaced samples (subpixel refinement). */
    private fun parabolaOffset(sm: Float, s0: Float, sp: Float): Float {
        val denom = sm - 2f * s0 + sp
        if (abs(denom) < 1e-9f) return 0f
        return (0.5f * (sm - sp) / denom).coerceIn(-1f, 1f)
    }

    /**
     * Subpixel translation aligning [cand] onto [ref]: integer SAD search then a 1D parabola fit on each axis
     * around the integer minimum. Returns (dx,dy) as floats. Recovers fractional hand-tremor shifts.
     */
    fun alignSubpixel(ref: FloatArray, cand: FloatArray, w: Int, h: Int, maxShift: Int): FloatArray {
        val int = alignInteger(ref, cand, w, h, maxShift)
        val dx0 = int[0]; val dy0 = int[1]
        val cx = dx0.coerceIn(-maxShift + 1, maxShift - 1)
        val cy = dy0.coerceIn(-maxShift + 1, maxShift - 1)
        val sxm = sad(ref, cand, w, h, cx - 1, dy0).toFloat()
        val sx0 = sad(ref, cand, w, h, cx, dy0).toFloat()
        val sxp = sad(ref, cand, w, h, cx + 1, dy0).toFloat()
        val sym = sad(ref, cand, w, h, dx0, cy - 1).toFloat()
        val sy0 = sad(ref, cand, w, h, dx0, cy).toFloat()
        val syp = sad(ref, cand, w, h, dx0, cy + 1).toFloat()
        return floatArrayOf(cx + parabolaOffset(sxm, sx0, sxp), cy + parabolaOffset(sym, sy0, syp))
    }

    /**
     * Robustness weight (Gaussian M-estimator) for a per-sample difference [diff] given the sensor noise
     * [sigma]. Small differences (noise / beneficial aliasing) merge (weight→1); large differences (local
     * motion, occlusion, misalignment) are rejected (weight→0), which is what prevents ghosting. [k] widens
     * the acceptance band (default 2.5σ).
     */
    fun robustWeight(diff: Float, sigma: Float, k: Float = 2.5f): Float {
        val s = (k * sigma).coerceAtLeast(1e-4f)
        val t = diff / s
        return exp(-0.5f * t * t)
    }

    /**
     * Robust weighted merge of ALIGNED frames (frame 0 is the base/reference). Each sample is weighted by its
     * robustness vs the base, so stationary detail averages down noise (~sqrt(N)) while moved/misaligned
     * samples are rejected and the base shows through (no ghost). Returns a new luma plane.
     */
    fun mergeAligned(frames: List<FloatArray>, w: Int, h: Int, sigma: Float): FloatArray {
        val n = w * h
        val out = FloatArray(n)
        if (frames.isEmpty()) return out
        val base = frames[0]
        for (i in 0 until n) {
            val b = base[i]
            var acc = b.toDouble(); var wsum = 1.0   // base always contributes (weight 1)
            for (f in 1 until frames.size) {
                val v = frames[f][i]
                val wt = robustWeight(abs(v - b), sigma).toDouble()
                acc += wt * v; wsum += wt
            }
            out[i] = (acc / wsum).toFloat()
        }
        return out
    }

    /** Theoretical noise-reduction factor for N equally-weighted aligned frames (sqrt(N)). */
    fun noiseGain(frameCount: Int): Float = kotlin.math.sqrt(frameCount.coerceAtLeast(1).toFloat())

    /** Bilinear sample of a luma plane at fractional (x,y), clamped to edges. Used by the grid reconstruction. */
    fun sampleBilinear(gray: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val xc = x.coerceIn(0f, (w - 1).toFloat()); val yc = y.coerceIn(0f, (h - 1).toFloat())
        val x0 = xc.toInt(); val y0 = yc.toInt()
        val x1 = minOf(x0 + 1, w - 1); val y1 = minOf(y0 + 1, h - 1)
        val fx = xc - x0; val fy = yc - y0
        val a = gray[y0 * w + x0]; val b = gray[y0 * w + x1]
        val c = gray[y1 * w + x0]; val d = gray[y1 * w + x1]
        return a * (1 - fx) * (1 - fy) + b * fx * (1 - fy) + c * (1 - fx) * fy + d * fx * fy
    }

    /**
     * True super-resolution reconstruction onto a finer grid ([scale]× each axis). This is what separates SR
     * from plain denoise: each input sample is splatted at its SUBPIXEL position (base coord + the frame's
     * fractional offset) on the higher-resolution output grid, so the fractional hand-tremor shifts fill in
     * detail a single-frame upscale cannot. Robustness weights reject moved/misaligned samples (anti-ghost).
     *
     * [frames] are luma planes; [offsets] are the per-frame (dx,dy) translations aligning each onto frame 0
     * (the base, offset 0). Output is `w*scale × h*scale`. Where no measurement lands (a hole), the base is
     * bilinearly upscaled — interpolation, never invented texture. Memory is bounded by the (small, high-zoom)
     * working crop, independent of frame count.
     */
    fun reconstruct(frames: List<FloatArray>, offsets: List<FloatArray>, w: Int, h: Int, scale: Int, sigma: Float): FloatArray {
        val s = scale.coerceAtLeast(1)
        val ow = w * s; val oh = h * s
        val sum = FloatArray(ow * oh)
        val wgt = FloatArray(ow * oh)
        if (frames.isEmpty()) return sum
        val base = frames[0]
        for (f in frames.indices) {
            val plane = frames[f]
            val dx = if (f < offsets.size) offsets[f][0] else 0f
            val dy = if (f < offsets.size) offsets[f][1] else 0f
            for (y in 0 until h) {
                val by = (y + dy) * s
                for (x in 0 until w) {
                    val bx = (x + dx) * s
                    if (bx < 0f || by < 0f || bx > ow - 1f || by > oh - 1f) continue
                    val v = plane[y * w + x]
                    // Robustness vs the base at the corresponding subpixel location (frame 0 always weight 1).
                    val ref = if (f == 0) v else sampleBilinear(base, w, h, x + dx, y + dy)
                    val wt = if (f == 0) 1f else robustWeight(abs(v - ref), sigma)
                    if (wt <= 1e-4f) continue
                    // Bilinear splat of v*wt onto the four neighbouring output pixels.
                    val x0 = bx.toInt(); val y0 = by.toInt()
                    val x1 = minOf(x0 + 1, ow - 1); val y1 = minOf(y0 + 1, oh - 1)
                    val fx = bx - x0; val fy = by - y0
                    splat(sum, wgt, ow, x0, y0, v, wt * (1 - fx) * (1 - fy))
                    splat(sum, wgt, ow, x1, y0, v, wt * fx * (1 - fy))
                    splat(sum, wgt, ow, x0, y1, v, wt * (1 - fx) * fy)
                    splat(sum, wgt, ow, x1, y1, v, wt * fx * fy)
                }
            }
        }
        val out = FloatArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) {
            val i = y * ow + x
            out[i] = if (wgt[i] > 1e-4f) sum[i] / wgt[i]
            else sampleBilinear(base, w, h, x.toFloat() / s, y.toFloat() / s)   // hole → honest interpolation
        }
        return out
    }

    private fun splat(sum: FloatArray, wgt: FloatArray, ow: Int, x: Int, y: Int, v: Float, wt: Float) {
        val i = y * ow + x
        sum[i] += v * wt; wgt[i] += wt
    }

    /** Fraction of frames whose alignment residual exceeds [maxResidual] — a scene-motion / reliability estimate. */
    fun motionEstimate(residuals: List<Float>, maxResidual: Float): Float {
        if (residuals.isEmpty()) return 0f
        val bad = residuals.count { it > maxResidual }
        return bad.toFloat() / residuals.size
    }
}
