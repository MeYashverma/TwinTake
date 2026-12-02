package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the curved zoom ruler's log mapping and arc geometry. */
class ArcZoomMathTest {

    @Test
    fun zoomToTRoundTrip() {
        for (z in listOf(1f, 2f, 5f, 15f, 30f, 100f)) {
            val t = ArcZoomMath.zoomToT(z, 1f, 100f)
            assertEquals(z, ArcZoomMath.tToZoom(t, 1f, 100f), z * 0.01f)
        }
    }

    @Test
    fun zoomToTBounds() {
        assertEquals(0f, ArcZoomMath.zoomToT(1f, 1f, 100f), 1e-4f)
        assertEquals(1f, ArcZoomMath.zoomToT(100f, 1f, 100f), 1e-4f)
        assertEquals(0f, ArcZoomMath.zoomToT(0.1f, 1f, 100f), 1e-4f)   // clamped
    }

    @Test
    fun arcCenterIsLowest() {
        val cy = 20f; val sag = 15f
        assertTrue(ArcZoomMath.arcY(0f, cy, sag) > ArcZoomMath.arcY(1f, cy, sag))
        assertTrue(ArcZoomMath.arcY(0f, cy, sag) > ArcZoomMath.arcY(-1f, cy, sag))
        assertEquals(cy + sag, ArcZoomMath.arcY(0f, cy, sag), 1e-4f)
        assertEquals(cy, ArcZoomMath.arcY(1f, cy, sag), 1e-4f)
    }

    @Test
    fun arcWithinBounds() {
        for (u in listOf(-1f, -0.5f, 0f, 0.5f, 1f)) {
            val y = ArcZoomMath.arcY(u, 20f, 15f)
            assertTrue(y in 20f..35f)
        }
    }

    @Test
    fun ticksSpanAndCount() {
        val t = ArcZoomMath.ticks(40, 5)
        assertEquals(41, t.size)
        assertEquals(-1f, t.first().u, 1e-4f)
        assertEquals(1f, t.last().u, 1e-4f)
        assertTrue(t.first().major)
    }

    @Test
    fun labelUMonotonic() {
        val a = ArcZoomMath.labelU(2f, 1f, 100f)
        val b = ArcZoomMath.labelU(30f, 1f, 100f)
        assertTrue(b > a)
    }

    @Test
    fun isActiveNearPreset() {
        assertTrue(ArcZoomMath.isActive(30f, 30f))
        assertTrue(!ArcZoomMath.isActive(45f, 30f))
    }
}
