package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhanceModeTest {

    @Test fun offNeverEnhances() {
        assertFalse(EnhanceMode.shouldEnhance(EnhanceMode.OFF, zoom = 10f, usableFrames = 12, motion = 0f))
    }

    @Test fun autoGatesOnZoomFramesAndMotion() {
        // Low zoom → no benefit.
        assertFalse(EnhanceMode.shouldEnhance(EnhanceMode.AUTO, 1.0f, 8, 0f))
        // High zoom, enough frames, low motion → enhance.
        assertTrue(EnhanceMode.shouldEnhance(EnhanceMode.AUTO, 5f, 8, 0.1f))
        // High motion → decline (keep original, avoid ghosting).
        assertFalse(EnhanceMode.shouldEnhance(EnhanceMode.AUTO, 5f, 8, 0.6f))
        // Too few frames → decline.
        assertFalse(EnhanceMode.shouldEnhance(EnhanceMode.AUTO, 5f, 2, 0f))
    }

    @Test fun enhancedRequiresMinFramesOnly() {
        assertTrue(EnhanceMode.shouldEnhance(EnhanceMode.ENHANCED, 1.0f, 3, 0.9f))
        assertFalse(EnhanceMode.shouldEnhance(EnhanceMode.ENHANCED, 5f, 2, 0f))
    }

    @Test fun recommendedFramesScalesWithLight() {
        assertEquals(1, EnhanceMode.recommendedFrames(1.0f, lowLight = false))   // below threshold → single
        assertEquals(7, EnhanceMode.recommendedFrames(5f, lowLight = false))
        assertEquals(EnhanceMode.MAX_FRAMES, EnhanceMode.recommendedFrames(5f, lowLight = true))
    }

    @Test fun frameBudgetBounded() {
        assertTrue(EnhanceMode.MAX_FRAMES <= 12)
        assertTrue(EnhanceMode.MIN_FRAMES >= 3)
        for (zoom in floatArrayOf(2f, 10f, 30f)) for (low in booleanArrayOf(true, false)) {
            val n = EnhanceMode.recommendedFrames(zoom, low)
            assertTrue(n in 1..EnhanceMode.MAX_FRAMES)
        }
    }

    @Test fun fromNameRoundTrip() {
        for (m in EnhanceMode.entries) assertEquals(m, EnhanceMode.fromName(m.name))
        assertEquals(EnhanceMode.AUTO, EnhanceMode.fromName(null))
        assertEquals(EnhanceMode.AUTO, EnhanceMode.fromName("nonsense"))
    }

    @Test fun labels() {
        assertEquals("Off", EnhanceMode.OFF.label)
        assertEquals("Auto", EnhanceMode.AUTO.label)
        assertEquals("Enhanced", EnhanceMode.ENHANCED.label)
    }
}
