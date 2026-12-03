package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DetailEnhanceTest {

    private val w = 32
    private val h = 24

    @Test fun kernelNormalizedAndSymmetric() {
        for (r in intArrayOf(1, 3, 8)) {
            val k = DetailEnhance.gaussianKernel(r)
            assertEquals(2 * r + 1, k.size)
            assertEquals(1f, k.sum(), 1e-4f)
            for (i in 0..r) assertEquals(k[r + i], k[r - i], 1e-5f)
            assertTrue(k[r] >= k[0])   // center is the peak
        }
    }

    @Test fun blurPreservesConstant() {
        val flat = FloatArray(w * h) { 137f }
        val b = DetailEnhance.blur(flat, w, h, 3)
        for (v in b) assertEquals(137f, v, 1e-2f)
    }

    @Test fun blurSmoothsAnEdge() {
        val a = FloatArray(w * h) { if (it % w < w / 2) 100f else 200f }
        val b = DetailEnhance.blur(a, w, h, 3)
        // The sharp step becomes a gradient: some interior values land strictly between 100 and 200.
        assertTrue(b.any { it > 105f && it < 195f })
    }

    @Test fun unsharpZeroIsNoOp() {
        val a = FloatArray(w * h) { (it % w) * 8f }
        val copy = a.copyOf()
        DetailEnhance.unsharp(a, w, h, 2, 0f)
        for (i in a.indices) assertEquals(copy[i], a[i], 1e-4f)
    }

    @Test fun unsharpIncreasesEdgeContrast() {
        val a = FloatArray(w * h) { if (it % w < w / 2) 100f else 200f }
        DetailEnhance.unsharp(a, w, h, 2, 0.8f)
        // Overshoot: bright side near the edge goes above 200, dark side below 100.
        assertTrue("expected overshoot >200, max=${a.max()}", a.max() > 200f)
        assertTrue("expected undershoot <100, min=${a.min()}", a.min() < 100f)
    }

    @Test fun clarityZeroIsNoOp() {
        val a = FloatArray(w * h) { 128f + (it % w) }
        val copy = a.copyOf()
        DetailEnhance.clarity(a, w, h, 6, 0f)
        for (i in a.indices) assertEquals(copy[i], a[i], 1e-4f)
    }

    @Test fun clarityLeavesExtremesAlmostUntouched() {
        // Pure black and pure white have mid-weight 0 → clarity must not push them.
        val a = FloatArray(w * h) { if (it % 2 == 0) 0f else 255f }
        val copy = a.copyOf()
        DetailEnhance.clarity(a, w, h, 4, 0.4f)
        for (i in a.indices) assertEquals(copy[i], a[i], 1e-3f)
    }

    @Test fun enhanceFlatImageUnchanged() {
        val a = FloatArray(w * h) { 128f }
        DetailEnhance.enhance(a, w, h, 1f)
        for (v in a) assertEquals(128f, v, 1e-2f)
    }

    @Test fun enhanceRaisesLocalDetail() {
        // A mid-tone texture; enhancement should increase its variance (more local contrast).
        val a = FloatArray(w * h) { 128f + 20f * kotlin.math.sin((it % w) * 0.9).toFloat() }
        val before = variance(a)
        DetailEnhance.enhance(a, w, h, 1f)
        val after = variance(a)
        assertTrue("detail variance should rise: before=$before after=$after", after > before)
    }

    @Test fun strongerStrengthMoreEffect() {
        val base = FloatArray(w * h) { 128f + 20f * kotlin.math.sin((it % w) * 0.9).toFloat() }
        val weak = base.copyOf(); DetailEnhance.enhance(weak, w, h, 0.4f)
        val strong = base.copyOf(); DetailEnhance.enhance(strong, w, h, 1f)
        assertTrue(variance(strong) > variance(weak))
    }

    private fun variance(a: FloatArray): Double {
        val m = a.average()
        var s = 0.0; for (v in a) { val d = v - m; s += d * d }; return s / a.size
    }
}
