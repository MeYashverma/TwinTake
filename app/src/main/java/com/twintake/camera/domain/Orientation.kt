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
     * @param desired upright rotation from sensor characteristics (deg, clockwise) = sensorOrientation
     *   ∓ deviceRotation (see [CropGeometry.outputRotation])
     * @param stHasBaked whether the ST transform already contains the SENSOR orientation
     * @param calibration user per-device offset (deg), always applied on top
     * @param sensorOrientation the camera's SENSOR_ORIENTATION, needed to separate the device rotation
     *   from the sensor mounting when the ST bakes the latter
     */
    fun appliedRotation(desired: Int, stHasBaked: Boolean, calibration: Int, sensorOrientation: Int): Int {
        // When the ST transform bakes the SENSOR orientation we must STILL apply the DEVICE rotation, or
        // the preview never turns with the device/display — it stays stuck at the sensor upright and is
        // 90° off in landscape (the reported bug). `desired` = sensorOrientation ∓ deviceRotation, so the
        // device part is `desired − sensorOrientation`. Previously this returned only `calibration`,
        // dropping the device rotation entirely. Non-baked path is unchanged (apply the full desired).
        val base = if (stHasBaked) desired - sensorOrientation else desired
        return norm(base + calibration)
    }

    /**
     * The TOTAL on-screen rotation used for aspect/crop math. Whether or not the ST bakes the sensor
     * orientation, the viewer sees `desired + calibration` (baked sensor + shader device-part sums back to
     * `desired`). Using this directly guarantees the center-crop/cover uses the same orientation the image
     * is actually displayed in, for rear AND front, in every device orientation. [stHasBaked] is kept for
     * call-site compatibility but no longer changes the result.
     */
    fun aspectRotation(desired: Int, stHasBaked: Boolean, calibration: Int): Int =
        norm(desired + calibration)

    /**
     * Raw gravity-orientation bucket (Iteration 24 P2). [orientationDeg] is the
     * OrientationEventListener angle (0 = natural portrait, 90/180/270 = the three other uprights).
     * Returns the quarter-turn count used by [CropGeometry.outputRotation].
     */
    fun quarterTurnsFor(orientationDeg: Int): Int = when {
        orientationDeg >= 315 || orientationDeg < 45 -> 0
        orientationDeg < 135 -> 3
        orientationDeg < 225 -> 2
        else -> 1
    }

    /**
     * Hysteresis bucket (Iteration 24 P2): a small tilt must never flip the whole image between
     * uprights. The raw buckets switch at exact 45° boundaries, so sensor noise while the phone sits
     * near a boundary (e.g. 44°–46°) would snap the preview 90° back and forth. We keep the CURRENT
     * bucket until the angle is at least [hysteresisDeg] degrees INTO the neighbouring bucket — a
     * deliberate rotation still switches promptly, but jitter around a boundary cannot. Symmetric in
     * both directions and across the 0°/360° wrap.
     */
    fun quarterTurnsStable(orientationDeg: Int, currentTurns: Int, hysteresisDeg: Int = 10): Int {
        val raw = quarterTurnsFor(orientationDeg)
        if (raw == currentTurns) return currentTurns
        val center = when (currentTurns) { 0 -> 0; 3 -> 90; 2 -> 180; else -> 270 }
        // Shortest angular distance (0..180) from the current bucket's center, wrapping at 360.
        val dist = abs(((orientationDeg - center + 540) % 360) - 180)
        return if (dist < 45 + hysteresisDeg) currentTurns else raw
    }

    private fun norm(deg: Int): Int = ((deg % 360) + 360) % 360
}
