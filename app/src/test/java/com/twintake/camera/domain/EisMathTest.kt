package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EisMathTest {

    @Test
    fun marginGrowsWithHorizonAndZoomLock() {
        assertEquals(EisMath.BASE_MARGIN, EisMath.margin(false, false), 1e-4f)
        assertEquals(EisMath.HORIZON_MARGIN, EisMath.margin(true, false), 1e-4f)
        assertEquals(EisMath.HORIZON_MARGIN, EisMath.margin(false, true), 1e-4f)
        assertTrue(EisMath.HORIZON_MARGIN > EisMath.BASE_MARGIN)
    }

    @Test
    fun lowPassConverges() {
        var v = 0f
        repeat(200) { v = EisMath.lowPass(v, 1f, 0.1f) }
        assertEquals(1f, v, 1e-3f)
    }

    @Test
    fun lowPassAlphaZeroHolds() {
        assertEquals(0.5f, EisMath.lowPass(0.5f, 1f, 0f), 1e-6f)
    }

    @Test
    fun zoomLockSmoothsHarder() {
        val base = EisMath.smoothingAlpha(1f, false)
        val mid = EisMath.smoothingAlpha(20f, false)
        val lock = EisMath.smoothingAlpha(80f, true)
        assertTrue(lock < mid)
        assertTrue(mid < base)
    }

    @Test
    fun offsetClampedToHalfMargin() {
        val m = 0.12f
        assertEquals(0.06f, EisMath.clampOffset(0.5f, m), 1e-4f)
        assertEquals(-0.06f, EisMath.clampOffset(-0.5f, m), 1e-4f)
        assertEquals(0.02f, EisMath.clampOffset(0.02f, m), 1e-4f)
    }

    @Test
    fun horizonCounterRollsAndClamps() {
        assertEquals(-5f, EisMath.horizonCorrection(5f, true), 1e-4f)
        assertEquals(15f, EisMath.horizonCorrection(-40f, true), 1e-4f)
        assertEquals(-15f, EisMath.horizonCorrection(40f, true), 1e-4f)
        assertEquals(0f, EisMath.horizonCorrection(40f, false), 1e-4f)
    }

    @Test
    fun levelDetection() {
        assertTrue(EisMath.isLevel(0.5f))
        assertTrue(EisMath.isLevel(-1f))
        assertFalse(EisMath.isLevel(2f))
    }

    @Test
    fun maxRotationShrinksWithMargin() {
        assertTrue(EisMath.maxRotationForMargin(0.2f) > EisMath.maxRotationForMargin(0.1f))
        assertTrue(EisMath.maxRotationForMargin(0.12f) > 0f)
    }

    @Test
    fun timeConstantGrowsWithZoomAndUltra() {
        val base = EisMath.timeConstantSeconds(1f, false, false)
        val mid = EisMath.timeConstantSeconds(20f, false, false)
        val high = EisMath.timeConstantSeconds(80f, false, false)
        assertTrue(mid > base)
        assertTrue(high > mid)
        assertTrue(EisMath.timeConstantSeconds(1f, false, true) > base)   // ultra smooths harder
        assertTrue(EisMath.timeConstantSeconds(80f, true, false) >= high) // zoom-lock damping
    }

    @Test
    fun alphaForDtIsRateIndependent() {
        val tau = 0.3f
        val aFast = EisMath.alphaForDt(0.005f, tau)   // 200 Hz
        val aSlow = EisMath.alphaForDt(0.02f, tau)    // 50 Hz
        assertTrue(aFast in 0f..1f)
        assertTrue(aSlow > aFast)                      // higher rate -> smaller per-sample alpha
        assertEquals(0f, EisMath.alphaForDt(0f, tau), 1e-6f)
        // Same elapsed time (5 s) converges to the same value regardless of sample rate.
        var vFast = 0f
        var vSlow = 0f
        repeat(1000) { vFast = EisMath.lowPass(vFast, 1f, aFast) }
        repeat(250) { vSlow = EisMath.lowPass(vSlow, 1f, aSlow) }
        assertEquals(vFast, vSlow, 0.02f)
    }

    @Test
    fun coverOverscanNearUnityWhenNoWarp() {
        // Hardware-only stabilization (no custom warp): overscan is just the 1% rounding safety, so the
        // wide 16:9 framing is essentially unchanged (no big zoom).
        val g = EisMath.coverOverscan(0f, 0f, 0f, 0.75f, EisMath.EDGE_GUARD_INSET)
        assertTrue(g in 1f..1.05f)
    }

    @Test
    fun coverOverscanGrowsWithWarpAndRoll() {
        val base = EisMath.coverOverscan(0f, 0f, 0f, 0.75f, 0.1f)
        val shifted = EisMath.coverOverscan(0.06f, 0.04f, 0f, 0.75f, 0.1f)
        val rolled = EisMath.coverOverscan(0f, 0f, 10f, 0.75f, 0.1f)
        assertTrue(shifted > base)   // translation adds headroom on the exact axis
        assertTrue(rolled > base)    // horizon roll adds headroom so corners never peek black
        assertTrue(rolled <= 1.7f)   // bounded zoom
    }

    @Test
    fun rollCapacityNeverExceedsMarginAbsorption() {
        // A 0.20 margin absorbs ~11.3 deg, less than the nominal 15: roll must clamp to the capacity so a
        // tilted frame still covers the window (no black corners).
        val cap = EisMath.rollCapacityDeg(EisMath.HORIZON_MARGIN)
        assertTrue(cap <= EisMath.MAX_HORIZON_DEG)
        assertTrue(cap <= EisMath.maxRotationForMargin(EisMath.HORIZON_MARGIN) + 1e-3f)
        assertTrue(cap > 0f)
        // A generous margin can use the full nominal horizon range.
        assertEquals(EisMath.MAX_HORIZON_DEG, EisMath.rollCapacityDeg(0.6f), 1e-3f)
    }
}
