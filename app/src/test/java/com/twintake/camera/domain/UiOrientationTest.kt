package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiOrientationTest {

    @Test fun iconRotationPerBucket() {
        assertEquals(0f, UiOrientation.iconRotationDeg(0), 1e-4f)
        assertEquals(90f, UiOrientation.iconRotationDeg(3), 1e-4f)
        assertEquals(180f, UiOrientation.iconRotationDeg(2), 1e-4f)
        assertEquals(270f, UiOrientation.iconRotationDeg(1), 1e-4f)
    }

    @Test fun iconRotationOutOfRangeIsUpright() {
        assertEquals(0f, UiOrientation.iconRotationDeg(7), 1e-4f)
        assertEquals(0f, UiOrientation.iconRotationDeg(-1), 1e-4f)
    }

    @Test fun shortestDeltaTakesShortWay() {
        assertEquals(90f, UiOrientation.shortestDelta(270f, 0f), 1e-3f)     // not -270
        assertEquals(-90f, UiOrientation.shortestDelta(0f, 270f), 1e-3f)    // not +270
        assertEquals(90f, UiOrientation.shortestDelta(0f, 90f), 1e-3f)
        assertEquals(0f, UiOrientation.shortestDelta(45f, 45f), 1e-3f)
        assertEquals(180f, kotlin.math.abs(UiOrientation.shortestDelta(0f, 180f)), 1e-3f)
    }

    @Test fun shortestDeltaAlwaysInRange() {
        for (a in 0 until 360 step 15) for (b in 0 until 360 step 15) {
            val d = UiOrientation.shortestDelta(a.toFloat(), b.toFloat())
            assertTrue("delta $a->$b = $d", d >= -180f - 1e-3f && d <= 180f + 1e-3f)
        }
    }

    @Test fun landscapeBuckets() {
        assertTrue(UiOrientation.isLandscapeBucket(1))
        assertTrue(UiOrientation.isLandscapeBucket(3))
        assertFalse(UiOrientation.isLandscapeBucket(0))
        assertFalse(UiOrientation.isLandscapeBucket(2))
    }

    @Test fun rotationConsistentWithStableBuckets() {
        // A deliberate rotation through the hysteresis buckets yields a well-defined glyph angle at each.
        for (deg in intArrayOf(0, 90, 180, 270)) {
            val turns = Orientation.quarterTurnsFor(deg)
            val rot = UiOrientation.iconRotationDeg(turns)
            assertTrue(rot in 0f..270f)
        }
    }
}
