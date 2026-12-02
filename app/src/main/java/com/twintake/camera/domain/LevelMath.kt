package com.twintake.camera.domain

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Camera horizontal-level math (P6), kept independent of the EIS warp.
 *
 * Roll is derived from the GRAVITY vector projected onto the screen plane, using the rotation-vector
 * rotation matrix (device -> world). This is robust at every pitch — unlike SensorManager.getOrientation
 * whose roll term degenerates (gimbal lock) when the phone points up/down, causing the level to jump.
 * The result is remapped to the upright UI orientation so portrait AND landscape both read 0 when level,
 * and lightly low-passed with angle wrapping so intentional rotation is smooth and never jumps at ±180.
 */
object LevelMath {

    /**
     * Device-frame roll (degrees, clockwise positive) from a device->world rotation matrix, or null
     * when the screen is near face-up/face-down (gravity almost perpendicular to the screen, so roll
     * is physically undefined). Gravity in the device screen plane is (-R[6], -R[7]); screen-down is -Y.
     */
    fun rollFromRotationMatrix(r: FloatArray): Float? {
        if (r.size < 9) return null
        val gx = -r[6]
        val gy = -r[7]
        val mag = hypot(gx, gy)
        if (mag < 0.15f) return null   // screen within ~9deg of horizontal: roll undefined
        return Math.toDegrees(atan2(gx.toDouble(), -gy.toDouble())).toFloat()
    }

    /** Normalize to (-180, 180]. */
    fun normalize(deg: Float): Float {
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        return d
    }

    /**
     * Remap a device-frame roll to the upright UI orientation. [quarterTurns] is the physical device
     * rotation (0..3) and [displayRotationDeg] any additional display rotation; together they are the
     * rotation the preview compensates, so a level shot reads 0 in both portrait and landscape.
     */
    fun forDisplay(deviceRollDeg: Float, quarterTurns: Int, displayRotationDeg: Int = 0): Float =
        normalize(deviceRollDeg - (quarterTurns * 90 + displayRotationDeg))

    /** Angle-wrapping exponential low-pass: smoothing never jumps across the ±180 seam. */
    fun smooth(prev: Float, target: Float, alpha: Float): Float {
        val d = normalize(target - prev)
        return normalize(prev + d * alpha.coerceIn(0f, 1f))
    }

    /** True when within [toleranceDeg] of level. */
    fun isLevel(rollDeg: Float, toleranceDeg: Float = 1f): Boolean =
        kotlin.math.abs(normalize(rollDeg)) <= toleranceDeg
}
