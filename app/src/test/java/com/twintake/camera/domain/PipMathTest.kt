package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for the resizable PiP mini bounds (P8). */
class PipMathTest {

    @Test
    fun scaleClampedToBounds() {
        assertEquals(PipMath.MIN_SCALE, PipMath.clampScale(0.1f), 1e-4f)
        assertEquals(PipMath.MAX_SCALE, PipMath.clampScale(10f), 1e-4f)
        assertEquals(1.3f, PipMath.clampScale(1.3f), 1e-4f)
    }

    @Test
    fun pinchResizesWithinBounds() {
        assertEquals(1.5f, PipMath.resized(1f, 1.5f), 1e-4f)
        assertEquals(PipMath.MAX_SCALE, PipMath.resized(2f, 2f), 1e-4f)
        assertEquals(PipMath.MIN_SCALE, PipMath.resized(1f, 0.1f), 1e-4f)
    }

    @Test
    fun widthScalesAndCaps() {
        // 1000px stage, 0.42 base, scale 1 -> 420px.
        assertEquals(420f, PipMath.miniWidth(1000f, 0.42f, 1f, 0.70f), 1e-3f)
        // Scale 2 -> 840 capped at 700 (0.70 of stage).
        assertEquals(700f, PipMath.miniWidth(1000f, 0.42f, 2f, 0.70f), 1e-3f)
    }

    @Test
    fun aspectNeverStretched() {
        // Width scales uniformly; the caller derives height = width / aspect, so proportions hold.
        val w1 = PipMath.miniWidth(1000f, 0.42f, 1f, 0.70f)
        val w2 = PipMath.miniWidth(1000f, 0.42f, 1.5f, 0.70f)
        assertTrue(w2 > w1)
        assertEquals(1.5f, w2 / w1, 1e-3f)
    }
}
