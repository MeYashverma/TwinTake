package com.twintake.camera.domain

import kotlin.math.abs

/**
 * Orientation helpers for the GL preview + recordings.
 *
 * The upright rotation is derived from SENSOR_ORIENTATION, LENS_FACING and the display/device
 * rotation (see [CropGeometry.outputRotation]) and applied in the shader on top of the
 * SurfaceTexture transform.
 *
 * IMPORTANT: on most Camera2 devices the buffer is in sensor orientation and the SurfaceTexture
 * transform is a pure Y-flip + stride scale, so we apply the full desired rotation. But some HALs
 * pre-rotate the buffer to display orientation, and the SurfaceTexture transform THEN ALREADY
 * CONTAINS the sensor orientation. Adding SENSOR_ORIENTATION on top of that double-rotates the
 * image (the upside-down / sideways preview seen on some phones). [stHasBakedRotation] detects that
 * case from the transform's off-diagonal terms; when true we use the ST transform as-is and do NOT
 * add the sensor rotation. The vertical flip is always left to the ST transform (the quad UVs are
 * the standard 0..1 with no manual `1 - v`).
 */
object Orientation {

    /**
     * True when the SurfaceTexture transform already applies a rotation (a pre-rotating HAL), so the
     * sensor orientation must NOT be added again.
     *
     * A pure flip/scale transform is diagonal (off-diagonals ~0). A baked 90/270 rotation makes the
     * off-diagonal terms dominate the diagonal. We only treat it as baked when the off-diagonal
     * magnitude clearly exceeds the diagonal, so normal stride scaling never triggers this.
     */
    fun stHasBakedRotation(st: FloatArray): Boolean {
        val a = st[0]; val b = st[1]; val c = st[4]; val d = st[5]
        val offDiag = maxOf(abs(b), abs(c))
        val diag = maxOf(abs(a), abs(d))
        return offDiag > diag && offDiag >= 0.5f
    }

    /**
     * The rotation to actually apply in the shader.
     * @param desired upright rotation from sensor characteristics (deg, clockwise)
     * @param stHasBaked whether the ST transform already contains the sensor orientation
     * @param calibration user per-device offset (deg), always applied on top
     */
    fun appliedRotation(desired: Int, stHasBaked: Boolean, calibration: Int): Int {
        val base = if (stHasBaked) 0 else desired
        return norm(base + calibration)
    }

    /**
     * The TOTAL on-screen rotation used for aspect/crop math: the shader rotation plus the quarter-turn
     * the SurfaceTexture transform bakes in when [stHasBaked]. A baked rotation is 90/270 (odd), so +90
     * gives the correct axis-swap parity. This guarantees the center-crop uses the same orientation the
     * image is actually displayed in — fixing squash when a HAL pre-rotates the buffer.
     */
    fun aspectRotation(desired: Int, stHasBaked: Boolean, calibration: Int): Int =
        norm(appliedRotation(desired, stHasBaked, calibration) + if (stHasBaked) 90 else 0)

    private fun norm(deg: Int): Int = ((deg % 360) + 360) % 360
}
