package com.twintake.camera.domain

import org.junit.Assert.assertEquals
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
    fun standardFlipHasNoRotation() {
        assertEquals(0, Orientation.stRotationDegrees(flipSt()))
        // Stride scale on the diagonal must not be mistaken for rotation.
        assertEquals(0, Orientation.stRotationDegrees(flipSt(sx = 1f, sy = 0.98f)))
    }

    @Test
    fun preRotatedBufferIsDetected() {
        // u-axis mapped to vertical => a ~ 0, b dominant (90 deg pre-rotation).
        val st = floatArrayOf(
            0f, 1f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        assertEquals(90, Orientation.stRotationDegrees(st))
    }

    @Test
    fun effectiveRotationRemovesAlreadyApplied() {
        // Standard device: desired 90, ST applies 0 -> 90.
        assertEquals(90, Orientation.effectiveRotation(90, 0))
        // Pre-rotating device: desired 90, ST already applied 90 -> 0 (no double rotation).
        assertEquals(0, Orientation.effectiveRotation(90, 90))
        assertEquals(270, Orientation.effectiveRotation(0, 90))
        assertEquals(180, Orientation.effectiveRotation(90, 270))
    }

    @Test
    fun displayRotationIsIncluded() {
        // Portrait-locked display (0 deg) leaves the gravity-based result unchanged.
        assertEquals(90, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 0))
        // A display rotated 90 deg clockwise reduces the back-camera correction by 90.
        assertEquals(0, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 90))
        // Front camera adds the display rotation.
        assertEquals(0, CropGeometry.outputRotation(270, front = true, quarterTurns = 0, displayRotationDeg = 90))
    }
}
