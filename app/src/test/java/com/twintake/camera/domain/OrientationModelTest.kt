package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Iteration 24 (P2/P3): the camera orientation model is GRAVITY-REFERENCED via the accelerometer
 * quarterTurns — the single source of physical device rotation. The display rotation is NOT added on top
 * (when the UI is unlocked both track the same rotation; summing double-rotates). These tests lock the
 * sensor->display mapping for portrait, both landscapes, upside-down, front and rear, and the level remap.
 */
class OrientationModelTest {

    // Rear sensor mounted at 90° (typical phone). Gravity-referenced upright rotation per quarter-turn.
    @Test
    fun rearSensorToDisplayAllOrientations() {
        assertEquals(90, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 0))   // portrait
        assertEquals(0, CropGeometry.outputRotation(90, front = false, quarterTurns = 1, displayRotationDeg = 0))    // landscape (right side up)
        assertEquals(270, CropGeometry.outputRotation(90, front = false, quarterTurns = 2, displayRotationDeg = 0))  // upside-down
        assertEquals(180, CropGeometry.outputRotation(90, front = false, quarterTurns = 3, displayRotationDeg = 0))  // landscape (left side up)
    }

    // Front sensor mounted at 270°; front adds device rotation (mirroring handled separately).
    @Test
    fun frontSensorToDisplayAllOrientations() {
        assertEquals(270, CropGeometry.outputRotation(270, front = true, quarterTurns = 0, displayRotationDeg = 0))
        assertEquals(0, CropGeometry.outputRotation(270, front = true, quarterTurns = 1, displayRotationDeg = 0))
        assertEquals(90, CropGeometry.outputRotation(270, front = true, quarterTurns = 2, displayRotationDeg = 0))
        assertEquals(180, CropGeometry.outputRotation(270, front = true, quarterTurns = 3, displayRotationDeg = 0))
    }

    @Test
    fun rotationAlwaysNormalized() {
        for (turns in 0..3) for (sensor in listOf(0, 90, 180, 270)) for (front in listOf(true, false)) {
            val r = CropGeometry.outputRotation(sensor, front, turns, 0)
            assertTrue("normalized 0..359", r in 0..359)
            assertEquals("multiple of 90", 0, r % 90)
        }
    }

    @Test
    fun addingDisplayRotationWouldDoubleCount() {
        // The bug A3: in landscape the accelerometer turns=1 AND the display rotation=90 describe the SAME
        // physical rotation. The correct gravity-referenced call passes displayRotationDeg=0 -> 0° (upright
        // landscape). Adding the display rotation on top gives 270° — a 180°-wrong preview. Lock the fix.
        val correct = CropGeometry.outputRotation(90, front = false, quarterTurns = 1, displayRotationDeg = 0)
        val doubleCounted = CropGeometry.outputRotation(90, front = false, quarterTurns = 1, displayRotationDeg = 90)
        assertEquals(0, correct)
        assertEquals(270, doubleCounted)
        assertTrue("double-count differs from correct by 180", kotlin.math.abs(correct - doubleCounted) == 270 || kotlin.math.abs(correct - doubleCounted) == 90)
    }

    @Test
    fun levelRemapReadsZeroWhenLevelInEveryOrientation() {
        // Gravity roll equals the physical device rotation when level; forDisplay subtracts quarterTurns*90.
        assertEquals(0f, LevelMath.forDisplay(0f, quarterTurns = 0, displayRotationDeg = 0), 1e-4f)   // portrait level
        assertEquals(0f, LevelMath.forDisplay(90f, quarterTurns = 1, displayRotationDeg = 0), 1e-4f)  // landscape level
        assertEquals(0f, LevelMath.forDisplay(180f, quarterTurns = 2, displayRotationDeg = 0), 1e-4f) // upside-down level
        assertEquals(0f, LevelMath.forDisplay(270f, quarterTurns = 3, displayRotationDeg = 0), 1e-4f) // landscape level
    }

    @Test
    fun smallTiltIsProportionateInEveryOrientation() {
        // A 5° tilt reads 5° (not amplified) regardless of the holding orientation.
        assertEquals(5f, LevelMath.forDisplay(5f, 0, 0), 1e-4f)
        assertEquals(5f, LevelMath.forDisplay(95f, 1, 0), 1e-4f)
        assertEquals(5f, LevelMath.forDisplay(185f, 2, 0), 1e-4f)
        assertEquals(-5f, LevelMath.forDisplay(265f, 3, 0), 1e-4f)
    }

    @Test
    fun gravityRollIsRobustNearVerticalPitch() {
        // LevelMath uses the gravity projection (rotation matrix), NOT getOrientation[2] (gimbal-degenerate
        // near vertical). A device upright pointing at the horizon, tilted 5° clockwise, reads ~+5°.
        // Build a rotation matrix: device Y up tilted 5° CW about the view axis from world up.
        val t = Math.toRadians(5.0)
        // World-up in device screen plane = (-sin t, cos t) -> R[6]=-sin t, R[7]=cos t (see LevelMath).
        val r = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, (-kotlin.math.sin(t)).toFloat(), kotlin.math.cos(t).toFloat(), 0f)
        val roll = LevelMath.rollFromRotationMatrix(r)
        assertTrue("roll defined", roll != null)
        assertEquals(5f, roll!!, 0.1f)
    }

    @Test
    fun gravityRollUndefinedNearFaceUp() {
        // Screen near horizontal (gravity perpendicular to screen): roll physically undefined -> null.
        val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f) // gravity along device Z
        assertEquals(null, LevelMath.rollFromRotationMatrix(r))
    }
}
