package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationTest {

    /** Standard Camera2 ST matrix: pure Y-flip (column-major), no rotation. */
    private fun flipSt(sx: Float = 1f, sy: Float = 1f) = floatArrayOf(
        sx, 0f, 0f, 0f,
        0f, -sy, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, sy, 0f, 1f,
    )

    @Test
    fun standardFlipHasNoBakedRotation() {
        assertFalse(Orientation.stHasBakedRotation(flipSt()))
        // Stride scale on the diagonal must not be mistaken for a baked rotation.
        assertFalse(Orientation.stHasBakedRotation(flipSt(sx = 1f, sy = 0.98f)))
    }

    @Test
    fun preRotatedBufferIsDetected() {
        // Off-diagonal terms dominate => the ST transform already carries a 90/270 rotation.
        val st = floatArrayOf(
            0f, 1f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        assertTrue(Orientation.stHasBakedRotation(st))
        val st270 = floatArrayOf(
            0f, -1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        assertTrue(Orientation.stHasBakedRotation(st270))
    }

    @Test
    fun appliedRotationSkipsSensorWhenBaked() {
        // Standard device: apply the desired upright rotation.
        assertEquals(90, Orientation.appliedRotation(90, stHasBaked = false, calibration = 0))
        // Pre-rotating device: ST already upright -> add nothing (this fixes the 180° preview).
        assertEquals(0, Orientation.appliedRotation(90, stHasBaked = true, calibration = 0))
        assertEquals(0, Orientation.appliedRotation(270, stHasBaked = true, calibration = 0))
        // Calibration always applies on top, even when baked.
        assertEquals(90, Orientation.appliedRotation(90, stHasBaked = true, calibration = 90))
        assertEquals(180, Orientation.appliedRotation(90, stHasBaked = false, calibration = 90))
        assertEquals(0, Orientation.appliedRotation(270, stHasBaked = false, calibration = 90))
    }

    @Test
    fun displayRotationIsIncluded() {
        assertEquals(90, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 0))
        assertEquals(0, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 90))
        assertEquals(0, CropGeometry.outputRotation(270, front = true, quarterTurns = 0, displayRotationDeg = 90))
    }

    @Test
    fun aspectRotationMatchesOnScreenOrientation() {
        // Standard device: shader applies the full rotation, ST adds nothing.
        assertEquals(90, Orientation.aspectRotation(90, stHasBaked = false, calibration = 0))
        // Pre-rotating HAL: shader adds 0 but the ST bakes a quarter-turn -> total 90 (odd -> swap).
        assertEquals(90, Orientation.aspectRotation(90, stHasBaked = true, calibration = 0))
        assertEquals(90, Orientation.aspectRotation(270, stHasBaked = true, calibration = 0))
        // The aspect swap parity must agree whether or not the HAL bakes the rotation.
        val standard = Orientation.aspectRotation(90, stHasBaked = false, calibration = 0)
        val baked = Orientation.aspectRotation(90, stHasBaked = true, calibration = 0)
        assertEquals((standard / 90) % 2, (baked / 90) % 2)
        // Calibration shifts the total rotation.
        assertEquals(180, Orientation.aspectRotation(90, stHasBaked = false, calibration = 90))
        assertEquals(180, Orientation.aspectRotation(90, stHasBaked = true, calibration = 90))
    }
}
