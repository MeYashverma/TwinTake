package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for the gravity-projection horizontal level (P6). */
class LevelMathTest {

    @Test
    fun uprightLevelReadsZero() {
        // Device Y -> world up (R[7]=1), device X horizontal (R[6]=0).
        val r = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertEquals(0f, LevelMath.rollFromRotationMatrix(r)!!, 1e-3f)
    }

    @Test
    fun clockwiseTiltReadsPositive() {
        val t = Math.toRadians(30.0)
        val r = FloatArray(9)
        r[6] = -kotlin.math.sin(t).toFloat()   // device X gains a downward world component
        r[7] = kotlin.math.cos(t).toFloat()
        assertEquals(30f, LevelMath.rollFromRotationMatrix(r)!!, 1e-2f)
    }

    @Test
    fun faceUpIsUndefined() {
        // Screen horizontal: gravity perpendicular to screen plane -> R[6]=R[7]=0.
        val r = FloatArray(9)
        r[8] = 1f
        assertNull(LevelMath.rollFromRotationMatrix(r))
    }

    @Test
    fun displayRemapLandscape() {
        assertEquals(0f, LevelMath.forDisplay(90f, quarterTurns = 1), 1e-3f)
        assertEquals(0f, LevelMath.forDisplay(0f, quarterTurns = 0), 1e-3f)
        assertEquals(0f, LevelMath.forDisplay(-90f, quarterTurns = 3), 1e-3f)
    }

    @Test
    fun normalizeWraps() {
        assertEquals(-170f, LevelMath.normalize(190f), 1e-3f)
        assertEquals(170f, LevelMath.normalize(-190f), 1e-3f)
        assertEquals(0f, LevelMath.normalize(360f), 1e-3f)
        assertEquals(180f, LevelMath.normalize(180f), 1e-3f)
        assertEquals(180f, LevelMath.normalize(-180f), 1e-3f)
    }

    @Test
    fun smoothCrossesSeamWithoutJump() {
        // 170 -> -170 should pass through 180 (short way), not sweep back through 0.
        val mid = LevelMath.smooth(170f, -170f, 0.5f)
        assertEquals(180f, mid, 1e-3f)
    }

    @Test
    fun isLevelTolerance() {
        assertTrue(LevelMath.isLevel(0.5f))
        assertTrue(LevelMath.isLevel(-0.9f))
        assertFalse(LevelMath.isLevel(2f))
        assertFalse(LevelMath.isLevel(180f))
    }
}
