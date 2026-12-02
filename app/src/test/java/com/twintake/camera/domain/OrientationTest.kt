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
        assertEquals(90, Orientation.appliedRotation(90, stHasBaked = false, calibration = 0, sensorOrientation = 90))
        // Pre-rotating device, PORTRAIT (desired == sensor): ST already upright -> device part 0.
        assertEquals(0, Orientation.appliedRotation(90, stHasBaked = true, calibration = 0, sensorOrientation = 90))
        assertEquals(0, Orientation.appliedRotation(270, stHasBaked = true, calibration = 0, sensorOrientation = 270))
        // Calibration always applies on top, even when baked.
        assertEquals(90, Orientation.appliedRotation(90, stHasBaked = true, calibration = 90, sensorOrientation = 90))
        assertEquals(180, Orientation.appliedRotation(90, stHasBaked = false, calibration = 90, sensorOrientation = 90))
        assertEquals(0, Orientation.appliedRotation(270, stHasBaked = false, calibration = 90, sensorOrientation = 270))
    }

    @Test
    fun bakedRotationStillAppliesDeviceRotationInLandscape() {
        // The reported bug: on a pre-rotating HAL the shader dropped the DEVICE rotation, so landscape was
        // stuck 90° off (Auto didn't work; a manual offset compensated). The device part = desired − sensor.
        // Rear sensor 90: desired per turns = 90/0/270/180 -> device part 0/270/180/90.
        assertEquals(0, Orientation.appliedRotation(90, stHasBaked = true, calibration = 0, sensorOrientation = 90))
        assertEquals(270, Orientation.appliedRotation(0, stHasBaked = true, calibration = 0, sensorOrientation = 90))
        assertEquals(180, Orientation.appliedRotation(270, stHasBaked = true, calibration = 0, sensorOrientation = 90))
        assertEquals(90, Orientation.appliedRotation(180, stHasBaked = true, calibration = 0, sensorOrientation = 90))
        // Invariant: baked sensor (90) + shader device-part == desired (upright) in EVERY orientation, so
        // the preview turns with the display instead of staying stuck. Auto (calibration 0) now works.
        for (turns in 0..3) {
            val desired = CropGeometry.outputRotation(90, front = false, quarterTurns = turns, displayRotationDeg = 0)
            val shader = Orientation.appliedRotation(desired, stHasBaked = true, calibration = 0, sensorOrientation = 90)
            assertEquals("total upright at turns=$turns", desired, (90 + shader) % 360)
        }
        // Front sensor 270 behaves the same (device part = desired − 270).
        for (turns in 0..3) {
            val desired = CropGeometry.outputRotation(270, front = true, quarterTurns = turns, displayRotationDeg = 0)
            val shader = Orientation.appliedRotation(desired, stHasBaked = true, calibration = 0, sensorOrientation = 270)
            assertEquals("front total upright at turns=$turns", desired, (270 + shader) % 360)
        }
    }

    @Test
    fun displayRotationIsIncluded() {
        assertEquals(90, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 0))
        assertEquals(0, CropGeometry.outputRotation(90, front = false, quarterTurns = 0, displayRotationDeg = 90))
        assertEquals(0, CropGeometry.outputRotation(270, front = true, quarterTurns = 0, displayRotationDeg = 90))
    }

    @Test
    fun aspectRotationMatchesOnScreenOrientation() {
        // Total on-screen rotation = desired + calibration, whether or not the HAL bakes the sensor rotation
        // (baked sensor + shader device-part sums back to desired). This drives the cover/crop aspect.
        assertEquals(90, Orientation.aspectRotation(90, stHasBaked = false, calibration = 0))
        assertEquals(90, Orientation.aspectRotation(90, stHasBaked = true, calibration = 0))
        assertEquals(270, Orientation.aspectRotation(270, stHasBaked = true, calibration = 0))
        // The aspect swap parity must agree whether or not the HAL bakes the rotation.
        val standard = Orientation.aspectRotation(90, stHasBaked = false, calibration = 0)
        val baked = Orientation.aspectRotation(90, stHasBaked = true, calibration = 0)
        assertEquals((standard / 90) % 2, (baked / 90) % 2)
        // Calibration shifts the total rotation.
        assertEquals(180, Orientation.aspectRotation(90, stHasBaked = false, calibration = 90))
        assertEquals(180, Orientation.aspectRotation(90, stHasBaked = true, calibration = 90))
    }

    // ---- Iteration 24 P2: upright bucket + hysteresis (small tilt must not flip the image) ----

    @Test
    fun rawBucketsMatchTheFourUprights() {
        assertEquals(0, Orientation.quarterTurnsFor(0))
        assertEquals(0, Orientation.quarterTurnsFor(44))
        assertEquals(3, Orientation.quarterTurnsFor(90))
        assertEquals(2, Orientation.quarterTurnsFor(180))
        assertEquals(1, Orientation.quarterTurnsFor(270))
        assertEquals(0, Orientation.quarterTurnsFor(315))
        assertEquals(0, Orientation.quarterTurnsFor(359))
    }

    @Test
    fun noiseNearABoundaryDoesNotFlipTheUpright() {
        // Sitting at 44 deg (portrait), sensor noise jittering 43..47 must NOT snap to landscape.
        for (a in 40..49) assertEquals(0, Orientation.quarterTurnsStable(a, currentTurns = 0))
        // Coming from landscape (turns 3, center 90), the same jitter must not snap back to portrait.
        for (a in 40..49) assertEquals(3, Orientation.quarterTurnsStable(a, currentTurns = 3))
    }

    @Test
    fun deliberateRotationStillSwitchesPromptly() {
        // 10 deg hysteresis: switch once clearly (>=55 deg from center) into the next bucket.
        assertEquals(3, Orientation.quarterTurnsStable(55, currentTurns = 0))
        assertEquals(3, Orientation.quarterTurnsStable(90, currentTurns = 0))
        assertEquals(2, Orientation.quarterTurnsStable(180, currentTurns = 3))
        assertEquals(1, Orientation.quarterTurnsStable(270, currentTurns = 2))
        assertEquals(0, Orientation.quarterTurnsStable(350, currentTurns = 1))
    }

    @Test
    fun hysteresisIsSymmetricAcrossTheWrap() {
        // Around the 0/360 wrap: from turns 1 (center 270), 316 deg is only 46 deg away -> stay;
        // 325 deg is 55 deg away -> switch to portrait. Mirrors the 44/55 behavior at the 45 boundary.
        assertEquals(1, Orientation.quarterTurnsStable(316, currentTurns = 1))
        assertEquals(0, Orientation.quarterTurnsStable(325, currentTurns = 1))
        // From portrait, 354 deg (6 deg the other way) stays portrait.
        assertEquals(0, Orientation.quarterTurnsStable(354, currentTurns = 0))
    }

    @Test
    fun stableBucketConvergesToRawWhenSettled() {
        // Once settled well inside a bucket, stable == raw for every upright.
        assertEquals(Orientation.quarterTurnsFor(10), Orientation.quarterTurnsStable(10, 0))
        assertEquals(Orientation.quarterTurnsFor(100), Orientation.quarterTurnsStable(100, 3))
        assertEquals(Orientation.quarterTurnsFor(190), Orientation.quarterTurnsStable(190, 2))
        assertEquals(Orientation.quarterTurnsFor(280), Orientation.quarterTurnsStable(280, 1))
    }
}
