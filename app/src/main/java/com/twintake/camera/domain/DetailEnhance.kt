package com.twintake.camera.domain

import kotlin.math.exp
import kotlin.math.max

/**
 * Honest detail enhancement for the multi-frame zoom pipeline (Iteration 25 revision).
 *
 * These are classical, measured operations — NOT generative, and clearly distinct from super-resolution:
 *  - **Gaussian unsharp mask** amplifies EXISTING edges (sharpening). It adds no information.
 *  - **Local contrast (clarity)** boosts mid-frequency, mid-tone contrast so real detail reads clearly.
 *
 * Their job is to make the *real* subpixel detail recovered by [MultiFrameSR] perceptible at high zoom —
 * the earlier pipeline's 0.35 box unsharp was too weak to see. They never invent texture. Pure,
 * allocation-bounded (a couple of scratch planes), unit-tested. Operates on a luma plane (0..255).
 */
object DetailEnhance {

    /** Normalized 1-D Gaussian kernel of the given [radius] (sigma = radius/2). Sums to 1, symmetric. */
    fun gaussianKernel(radius: Int): FloatArray {
        val r = radius.coerceAtLeast(1)
        val sigma = max(0.5f, r / 2f)
        val k = FloatArray(2 * r + 1)
        var sum = 0f
        for (i in -r..r) {
            val v = exp(-0.5f * (i * i) / (sigma * sigma))
            k[i + r] = v; sum += v
        }
        for (i in k.indices) k[i] /= sum
        return k
    }

    /** Separable Gaussian blur; returns a NEW plane. Edges clamp. */
    fun blur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val r = radius.coerceAtLeast(1)
        val k = gaussianKernel(r)
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var acc = 0f
                for (i in -r..r) acc += src[row + (x + i).coerceIn(0, w - 1)] * k[i + r]
                tmp[row + x] = acc
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = 0f
                for (i in -r..r) acc += tmp[(y + i).coerceIn(0, h - 1) * w + x] * k[i + r]
                out[y * w + x] = acc
            }
        }
        return out
    }

    /** Unsharp mask IN PLACE: luma += amount·(luma − blur(luma, radius)). No-op when amount ≤ 0. */
    fun unsharp(luma: FloatArray, w: Int, h: Int, radius: Int, amount: Float) {
        if (amount <= 0f) return
        val b = blur(luma, w, h, radius)
        for (i in luma.indices) luma[i] = (luma[i] + amount * (luma[i] - b[i])).coerceIn(0f, 255f)
    }

    /**
     * Local contrast / clarity IN PLACE: a large-radius unsharp weighted toward mid-tones (peak at 128,
     * fading to 0 at black/white) so it lifts local detail without amplifying shadow noise or clipping
     * highlights into halos. [amount] ≈ 0.2–0.4. No-op when amount ≤ 0.
     */
    fun clarity(luma: FloatArray, w: Int, h: Int, radius: Int, amount: Float) {
        if (amount <= 0f) return
        val b = blur(luma, w, h, radius)
        for (i in luma.indices) {
            val v = luma[i]
            val t = v / 255f
            val mid = 4f * t * (1f - t)
            luma[i] = (v + amount * mid * (v - b[i])).coerceIn(0f, 255f)
        }
    }

    /**
     * Combined detail pass on the super-resolved luma. [strength] 0..1 scales the amounts (Enhanced ≈ 1.0,
     * Auto ≈ 0.6). Multi-scale unsharp (fine + medium) then clarity. Honest sharpening/contrast only — the
     * real information comes from [MultiFrameSR]; this just makes it visible.
     */
    fun enhance(luma: FloatArray, w: Int, h: Int, strength: Float) {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return
        unsharp(luma, w, h, radius = 1, amount = 0.70f * s)   // fine detail
        unsharp(luma, w, h, radius = 3, amount = 0.35f * s)   // medium detail
        clarity(luma, w, h, radius = 8, amount = 0.30f * s)   // local contrast / pop
    }
}
