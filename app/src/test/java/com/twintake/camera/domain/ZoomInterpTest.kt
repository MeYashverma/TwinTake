package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomInterpTest {

    @Test
    fun stepMovesTowardTarget() {
        val next = ZoomInterp.step(1f, 10f, 0.016f)
        assertTrue(next > 1f && next < 10f)
    }

    @Test
    fun stepIsFrameRateIndependent() {
        // Two 16ms steps ≈ one 32ms step (exponential low-pass with dt-derived alpha).
        val a = ZoomInterp.step(ZoomInterp.step(1f, 10f, 0.016f), 10f, 0.016f)
        val b = ZoomInterp.step(1f, 10f, 0.032f)
        assertEquals(a, b, 0.05f)
    }

    @Test
    fun stepSnapsWhenClose() {
        assertEquals(10f, ZoomInterp.step(9.9999f, 10f, 0.016f), 0.001f)
    }

    @Test
    fun stepWithZeroDtReturnsTarget() {
        assertEquals(10f, ZoomInterp.step(1f, 10f, 0f), 0f)
    }

    @Test
    fun throttleFirstPushAlwaysPasses() {
        val t = HardwareZoomThrottle()
        assertTrue(t.shouldPush(2f, 0L))
    }

    @Test
    fun throttleRateLimitsRapidUpdates() {
        val t = HardwareZoomThrottle(minIntervalMs = 33L)
        assertTrue(t.shouldPush(1f, 0L))
        // Rapid changes within the interval are coalesced (not pushed).
        assertFalse(t.shouldPush(2f, 5L))
        assertFalse(t.shouldPush(3f, 10L))
        // After the interval, the latest value is pushed.
        assertTrue(t.shouldPush(4f, 40L))
        assertEquals(4f, t.lastValue, 0f)
    }

    @Test
    fun throttleIgnoresTinyChanges() {
        val t = HardwareZoomThrottle(epsilon = 0.01f)
        t.shouldPush(5f, 0L)
        assertFalse(t.shouldPush(5.005f, 100L))   // below epsilon, even after interval
        assertTrue(t.shouldPush(5.5f, 100L))
    }

    @Test
    fun throttleResetForcesNextPush() {
        val t = HardwareZoomThrottle()
        t.shouldPush(5f, 0L)
        t.reset()
        assertTrue(t.shouldPush(5f, 1L))
    }

    @Test
    fun guideEngagesEarlyWithHysteresis() {
        // Engages at 2x, stays active down to 1.7x, releases below.
        assertFalse(ZoomModel.guideActive(1.5f, wasActive = false))
        assertTrue(ZoomModel.guideActive(2f, wasActive = false))
        assertTrue(ZoomModel.guideActive(1.8f, wasActive = true))    // hysteresis holds
        assertFalse(ZoomModel.guideActive(1.6f, wasActive = true))   // released
        assertTrue(ZoomModel.guideActive(100f, wasActive = true))
    }
}
