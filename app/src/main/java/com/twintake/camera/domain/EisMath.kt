package com.twintake.camera.domain

import kotlin.math.abs

/**
 * Software EIS math. The GL renderer warps texture coordinates inside a crop margin so handheld
 * shake is absorbed without touching the recorded frame size. All functions are pure.
 */
object EisMath {

    /** Fraction of the crop reserved for stabilization (each side gets half). */
    const val BASE_MARGIN = 0.12f
    const val HORIZON_MARGIN = 0.20f
    const val MAX_HORIZON_DEG = 15f

    fun margin(horizonLock: Boolean, zoomLock: Boolean): Float = when {
        horizonLock || zoomLock -> HORIZON_MARGIN
        else -> BASE_MARGIN
    }

    /** Exponential low-pass. Smaller alpha = smoother (more latency). */
    fun lowPass(previous: Float, current: Float, alpha: Float): Float =
        previous + (current - previous) * alpha.coerceIn(0f, 1f)

    /**
     * Smoothing factor for the gyro low-pass. High zoom amplifies shake, so zoom-lock smooths
     * harder (and the larger margin pays for it).
     */
    fun smoothingAlpha(totalZoom: Float, zoomLock: Boolean): Float = when {
        zoomLock && totalZoom >= ZoomModel.ZOOM_LOCK_THRESHOLD -> 0.03f
        totalZoom >= ZoomModel.PIP_TRACKER_THRESHOLD -> 0.06f
        else -> 0.10f
    }

    /** Clamp a normalized warp offset so it never exposes outside the crop margin. */
    fun clampOffset(offset: Float, margin: Float): Float {
        val limit = margin / 2f
        return offset.coerceIn(-limit, limit)
    }

    /** Horizon correction: counter-roll clamped to the margin budget. */
    fun horizonCorrection(rollDegrees: Float, enabled: Boolean): Float {
        if (!enabled) return 0f
        return (-rollDegrees).coerceIn(-MAX_HORIZON_DEG, MAX_HORIZON_DEG)
    }

    /**
     * Maximum rotation (degrees) a crop of the given margin can absorb without showing edges.
     * Approximation for small angles: the corner sweep must stay inside the inset.
     */
    fun maxRotationForMargin(margin: Float): Float {
        val inset = margin / 2f
        return Math.toDegrees(kotlin.math.atan2(inset.toDouble(), 0.5)).toFloat()
    }

    fun isLevel(rollDegrees: Float, toleranceDeg: Float = 1f): Boolean =
        abs(rollDegrees) <= toleranceDeg
}
