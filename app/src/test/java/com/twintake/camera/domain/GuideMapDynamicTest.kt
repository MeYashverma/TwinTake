package com.twintake.camera.domain

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Iteration 23 (P1): the dynamic guide must communicate framing continuously from low to extreme zoom.
 * The rectangle shrinks monotonically as zoom rises, never leaves the overview, and keeps a minimum
 * visible size at 100x without falsifying the crop geometry (the true crop is sub-pixel there).
 */
class GuideMapDynamicTest {

    private val sw = 4032
    private val sh = 3024
    private val winAspect = 9f / 16f
    private val overviewAspect = sh.toFloat() / sw.toFloat()

    private fun rectAt(zoom: Float): ZoomModel.TrackerRect =
        GuideMap.effectiveCrop(
            sw, sh, 90, 90, 1f / zoom, 0.10f, 0f, 0f, 0f, false, winAspect, 1.02f, overviewAspect,
        )

    @Test
    fun rectangleShrinksMonotonicallyAcrossZoomRange() {
        val zooms = listOf(2f, 5f, 10f, 30f, 50f, 100f)
        val widths = zooms.map { rectAt(it).w }
        for (i in 1 until widths.size) {
            assertTrue("width must shrink as zoom rises (${zooms[i]})", widths[i] <= widths[i - 1] + 1e-4f)
        }
        assertTrue("low zoom shows a large rectangle", widths.first() > widths.last())
    }

    @Test
    fun rectangleAlwaysInsideOverview() {
        for (z in listOf(2f, 3f, 7f, 15f, 40f, 100f)) {
            val r = rectAt(z)
            assertTrue("cx in bounds at $z", r.cx in 0f..1f)
            assertTrue("cy in bounds at $z", r.cy in 0f..1f)
            assertTrue("w positive at $z", r.w > 0f && r.w <= 1f)
            assertTrue("h positive at $z", r.h > 0f && r.h <= 1f)
            assertTrue("left edge in bounds at $z", r.cx - r.w / 2f >= -1e-3f)
            assertTrue("right edge in bounds at $z", r.cx + r.w / 2f <= 1f + 1e-3f)
        }
    }

    @Test
    fun extremeZoomKeepsMinimumVisibleSize() {
        val r = rectAt(100f)
        // The renderer floors the long edge to ~12% of the window; the geometry floor here keeps it > 0.
        assertTrue("non-zero size at 100x", r.w >= 0.004f && r.h >= 0.004f)
    }

    @Test
    fun guideEngagesEarlyAndReleasesWithHysteresis() {
        // Engages at 2x (not only past 15x), so it animates as zoom increases from low.
        assertTrue(ZoomModel.guideActive(2f, wasActive = false))
        assertTrue(ZoomModel.guideActive(5f, wasActive = true))
        // Holds through small dips (hysteresis) but releases well below the threshold.
        assertTrue(ZoomModel.guideActive(1.8f, wasActive = true))
        assertTrue(!ZoomModel.guideActive(1.5f, wasActive = true))
    }
}
