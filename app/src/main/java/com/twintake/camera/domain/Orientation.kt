package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Orientation math for the GL preview + recordings.
 *
 * The desired upright rotation comes from SENSOR_ORIENTATION, LENS_FACING and the device/display
 * rotation (see [CropGeometry.outputRotation]). On the vast majority of Camera2 devices the camera
 * buffer is in sensor orientation and the SurfaceTexture transform is a pure Y-flip + scale, so we
 * apply the full desired rotation in the shader.
 *
 * A minority of HALs pre-rotate the buffer before it reaches the SurfaceTexture; on those the ST
 * transform itself carries a 90/180/270 rotation. Applying the full desired rotation on top would
 * double-rotate (the "sideways preview" seen on some phones). [stRotationDegrees] detects that case
 * from the transform matrix and [effectiveRotation] removes the already-applied part, so the same
 * code is upright on both standard and pre-rotating devices.
 */
object Orientation {

    /**
     * Clockwise rotation (degrees) that the SurfaceTexture transform already applies to the image.
     *
     * For a standard buffer the ST linear part is diagonal (Y-flip + stride scale): off-diagonals
     * are ~0, so this returns 0 and nothing changes. When a HAL pre-rotates the buffer the
     * off-diagonal terms dominate; we recover the nearest right-angle rotation from the direction
     * of the transformed u-axis.
     */
    fun stRotationDegrees(st: FloatArray): Int {
        val a = st[0]; val b = st[1]; val c = st[4]; val d = st[5]
        val offDiag = maxOf(abs(b), abs(c))
        val diag = maxOf(abs(a), abs(d))
        // Pure flip/scale (the normal case): never compensate.
        if (offDiag <= diag || offDiag < 0.5f) return 0
        val deg = Math.toDegrees(atan2(b.toDouble(), a.toDouble()))
        return norm90((deg / 90.0).roundToInt() * 90)
    }

    /** Desired rotation minus whatever the ST transform already applied. */
    fun effectiveRotation(desired: Int, stRotation: Int): Int = norm90(desired - stRotation)

    private fun norm90(deg: Int): Int = ((deg % 360) + 360) % 360
}
