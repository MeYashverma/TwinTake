package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTrackerTest {

    @Test
    fun trackerShowsPastThreshold() {
        assertTrue(!ZoomModel.showPipTracker(10f))
        assertTrue(ZoomModel.showPipTracker(15f))
        assertTrue(ZoomModel.showPipTracker(100f))
    }

    @Test
    fun fractionIsTrueZoomRegion() {
        // At 15x and 20x the rectangle equals the real 1/zoom crop (proportional).
        assertEquals(1f / 15f, ZoomModel.trackerFraction(15f), 1e-4f)
        assertEquals(1f / 20f, ZoomModel.trackerFraction(20f), 1e-4f)
    }

    @Test
    fun fractionShrinksWithZoom() {
        assertTrue(ZoomModel.trackerFraction(15f) > ZoomModel.trackerFraction(30f))
        assertTrue(ZoomModel.trackerFraction(30f) >= ZoomModel.trackerFraction(100f))
    }

    @Test
    fun fractionFlooredForVisibilityAtExtremeZoom() {
        // 1/100 = 0.01 would be invisible; floor keeps a legible rectangle.
        assertTrue(ZoomModel.trackerFraction(100f) >= 0.02f)
        assertTrue(ZoomModel.trackerFraction(1000f) >= 0.02f)
    }

    @Test
    fun fractionCeilingNearThreshold() {
        assertTrue(ZoomModel.trackerFraction(1f) <= 0.5f)
    }
}
