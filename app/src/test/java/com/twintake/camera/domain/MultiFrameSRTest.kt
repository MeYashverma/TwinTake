package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class MultiFrameSRTest {

    private val w = 24
    private val h = 18

    /** A textured luma plane (smooth gradient + sinusoidal detail) so alignment has signal. */
    private fun texture(): FloatArray {
        val a = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            a[y * w + x] = 100f + 40f * sin(x * 0.7).toFloat() + 25f * sin(y * 0.9).toFloat() + 0.5f * (x + y)
        }
        return a
    }

    /** Shift a plane by integer (dx,dy): out(x,y) = src(x-dx, y-dy), edges clamped. */
    private fun shift(src: FloatArray, dx: Int, dy: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = (x - dx).coerceIn(0, w - 1); val sy = (y - dy).coerceIn(0, h - 1)
            out[y * w + x] = src[sy * w + sx]
        }
        return out
    }

    @Test fun sharpnessFlatIsZero() {
        val flat = FloatArray(w * h) { 128f }
        assertEquals(0f, MultiFrameSR.sharpness(flat, w, h), 1e-3f)
    }

    @Test fun sharpnessRewardsDetail() {
        val smooth = FloatArray(w * h) { 128f + it % w }
        val detailed = texture()
        assertTrue(MultiFrameSR.sharpness(detailed, w, h) > MultiFrameSR.sharpness(smooth, w, h))
    }

    @Test fun bestBaseFramePicksSharpest() {
        val sharp = texture()
        val blurred = FloatArray(w * h) { 128f }
        val frames = listOf(blurred, sharp, blurred)
        assertEquals(1, MultiFrameSR.bestBaseFrame(frames, w, h))
    }

    @Test fun alignIntegerRecoversShift() {
        val ref = texture()
        // cand is ref shifted by (+3,-2); aligning cand onto ref needs (+3,-2) added to cand coords? verify:
        val cand = shift(ref, 3, -2)
        val d = MultiFrameSR.alignInteger(ref, cand, w, h, 5)
        assertEquals(3, d[0]); assertEquals(-2, d[1])
    }

    @Test fun alignIntegerZeroForIdentical() {
        val ref = texture()
        val d = MultiFrameSR.alignInteger(ref, ref, w, h, 4)
        assertEquals(0, d[0]); assertEquals(0, d[1])
    }

    @Test fun alignSubpixelRefinesFractionalShift() {
        val ref = texture()
        // Build a cand shifted by +2.4 px in x via bilinear sampling of ref.
        val cand = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            cand[y * w + x] = MultiFrameSR.sampleBilinear(ref, w, h, x - 2.4f, y.toFloat())
        }
        val d = MultiFrameSR.alignSubpixel(ref, cand, w, h, 5)
        assertTrue("dx≈2.4 got ${d[0]}", abs(d[0] - 2.4f) < 0.35f)
        assertTrue("dy≈0 got ${d[1]}", abs(d[1]) < 0.35f)
    }

    @Test fun robustWeightMergesNoiseRejectsMotion() {
        val sigma = 4f
        assertTrue(MultiFrameSR.robustWeight(0f, sigma) > 0.99f)          // identical → merge
        assertTrue(MultiFrameSR.robustWeight(2f, sigma) > 0.8f)           // small noise → mostly merge
        assertTrue(MultiFrameSR.robustWeight(40f, sigma) < 0.01f)         // big motion → reject
        assertTrue(MultiFrameSR.robustWeight(10f, sigma) > MultiFrameSR.robustWeight(20f, sigma))
    }

    @Test fun mergeReducesNoise() {
        val base = texture()
        val rng = Random(7)
        val frames = ArrayList<FloatArray>()
        frames += base
        repeat(7) {
            val noisy = FloatArray(w * h) { (base[it] + rng.nextFloat() * 20f - 10f) }
            frames += noisy
        }
        val merged = MultiFrameSR.mergeAligned(frames, w, h, sigma = 6f)
        fun mse(a: FloatArray, b: FloatArray): Double {
            var s = 0.0; for (i in a.indices) { val d = (a[i] - b[i]).toDouble(); s += d * d }; return s / a.size
        }
        val before = mse(frames[1], base)
        val after = mse(merged, base)
        assertTrue("merge should reduce noise: before=$before after=$after", after < before * 0.5)
    }

    @Test fun mergeRejectsGhost() {
        val base = FloatArray(w * h) { 100f }
        // A second frame with a bright moving blob that is NOT in the base.
        val moved = FloatArray(w * h) { 100f }
        for (y in 6 until 10) for (x in 6 until 10) moved[y * w + x] = 240f
        val merged = MultiFrameSR.mergeAligned(listOf(base, moved), w, h, sigma = 5f)
        // The blob region must stay close to the base (ghost rejected), not jump toward 240.
        val blob = merged[8 * w + 8]
        assertTrue("ghost should be rejected, got $blob", blob < 130f)
    }

    @Test fun reconstructSingleFrameMatchesUpscale() {
        val base = texture()
        val out = MultiFrameSR.reconstruct(listOf(base), listOf(floatArrayOf(0f, 0f)), w, h, 2, sigma = 6f)
        assertEquals(w * 2 * h * 2, out.size)
        // With one frame, reconstruction ≈ bilinear upscale of the base (no extra information).
        var maxErr = 0f
        for (y in 0 until h * 2) for (x in 0 until w * 2) {
            val ref = MultiFrameSR.sampleBilinear(base, w, h, x / 2f, y / 2f)
            maxErr = maxOf(maxErr, abs(out[y * (w * 2) + x] - ref))
        }
        assertTrue("single-frame SR ≈ upscale, maxErr=$maxErr", maxErr < 2f)
    }

    @Test fun reconstructRecoversSubpixelDetail() {
        // Ground truth at 2× resolution; base samples it on the integer grid, a second frame on the half grid.
        val ow = w * 2; val oh = h * 2
        val truth = FloatArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) truth[y * ow + x] = 128f + 60f * sin(x * 1.3).toFloat() * sin(y * 1.1).toFloat()
        val base = FloatArray(w * h)
        val half = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            base[y * w + x] = truth[(2 * y) * ow + 2 * x]
            half[y * w + x] = truth[(2 * y + 1) * ow + (2 * x + 1)]   // offset (+0.5,+0.5) in base coords
        }
        // half(x,y) = base(x+0.5, y+0.5) → aligning half onto base needs offset (+0.5,+0.5).
        val sr = MultiFrameSR.reconstruct(listOf(base, half), listOf(floatArrayOf(0f, 0f), floatArrayOf(0.5f, 0.5f)), w, h, 2, sigma = 30f)
        val up = FloatArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) up[y * ow + x] = MultiFrameSR.sampleBilinear(base, w, h, x / 2f, y / 2f)
        fun mse(a: FloatArray): Double { var s = 0.0; for (i in a.indices) { val d = (a[i] - truth[i]).toDouble(); s += d * d }; return s / a.size }
        val srErr = mse(sr); val upErr = mse(up)
        assertTrue("SR should beat plain upscale: sr=$srErr up=$upErr", srErr < upErr)
    }

    @Test fun motionEstimateCountsBadFrames() {
        val residuals = listOf(0.5f, 1.0f, 8.0f, 9.0f)
        assertEquals(0.5f, MultiFrameSR.motionEstimate(residuals, 5f), 1e-4f)
        assertEquals(0f, MultiFrameSR.motionEstimate(emptyList(), 5f), 1e-4f)
    }

    @Test fun noiseGainSqrtN() {
        assertEquals(1f, MultiFrameSR.noiseGain(1), 1e-4f)
        assertEquals(2f, MultiFrameSR.noiseGain(4), 1e-4f)
        assertEquals(3f, MultiFrameSR.noiseGain(9), 1e-4f)
    }
}
