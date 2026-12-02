package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Software EIS math. The GL renderer warps texture coordinates inside a crop margin so handheld
 * shake is absorbed without touching the recorded frame size. All functions are pure.
 */
object EisMath {

    /** Fraction of the crop reserved for stabilization (each side gets half). */
    const val BASE_MARGIN = 0.12f
    const val HORIZON_MARGIN = 0.20f
    const val MAX_HORIZON_DEG = 15f

    /**
     * Time constant for the render-side low-pass of the published warp (dx/dy/roll). The warp is the
     * high-frequency shake correction (smooth - current); the raw `current` orientation carries sensor
     * noise that shows up as frame-to-frame jitter. A light low-pass at the render rate removes that
     * jitter. It does NOT add steady-state pan latency (a constant pan offset passes through unchanged),
     * so pans stay smooth and steady instead of jittery.
     */
    const val OUTPUT_SMOOTH_TAU = 0.05f

    fun margin(horizonLock: Boolean, zoomLock: Boolean): Float = when {
        horizonLock || zoomLock -> HORIZON_MARGIN
        else -> BASE_MARGIN
    }

    /**
     * Base sampling inset for the cover-clip output (fraction of the frame, each side gets half).
     * The 16:9 view samples the FULL sensor width, which on many HALs includes optical-black / dummy
     * border columns at the edges (a solid black strip). Insetting the sampled region by this fraction
     * hides those borders on every side and keeps EIS warps from sampling outside the active array.
     * Small enough to preserve the wide framing; the user accepts a slight zoom for edge-to-edge video.
     */
    const val EDGE_GUARD_INSET = 0.10f

    /**
     * Uniform viewport overscan scale for the cover-clip output so that EIS translation / horizon roll
     * can NEVER expose cleared black on the window's otherwise-exact axis. The cover viewport overflows
     * the window on one axis only; this multiplies BOTH axes by (1 + 2*exposure) so the exact axis gains
     * per-side headroom >= the current warp + roll sweep. With no warp (hardware-only stabilization) the
     * exposure is just a 1% rounding safety, so the wide framing is essentially unchanged.
     */
    fun coverOverscan(dx: Float, dy: Float, rollDeg: Float, aspect: Float, inset: Float): Float {
        val z = 1f / (1f - inset.coerceIn(0f, 0.5f))
        val sinR = sin(abs(rollDeg) * (Math.PI.toFloat() / 180f))
        val a = if (aspect > 0f) aspect else 1f
        val cross = maxOf(a, 1f / a)
        val exposure = ((abs(dx) + abs(dy)) * z + sinR * cross + 0.01f).coerceAtMost(0.35f)
        return 1f + 2f * exposure
    }

    /**
     * Maximum horizon/roll correction (degrees) the current crop margin can actually absorb without
     * showing black corners. Clamping roll to this (instead of a fixed +/-15) guarantees the tilted
     * frame still covers the window — "clamp to the edges" rather than peeking black.
     */
    fun rollCapacityDeg(margin: Float): Float = minOf(MAX_HORIZON_DEG, maxRotationForMargin(margin))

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

    /**
     * Rate-independent smoothing time constant (seconds) for the gyro low-pass. A larger constant
     * means a smoother camera path (more shake absorbed, more pan latency). Damping increases with
     * zoom because shake is amplified optically; "Ultra" stabilization smooths harder still.
     */
    fun timeConstantSeconds(totalZoom: Float, zoomLock: Boolean, ultra: Boolean): Float {
        val base = when {
            zoomLock && totalZoom >= ZoomModel.ZOOM_LOCK_THRESHOLD -> 0.72f
            totalZoom >= 50f -> 0.66f
            totalZoom >= 10f -> 0.54f
            totalZoom >= ZoomModel.PIP_TRACKER_THRESHOLD -> 0.42f
            totalZoom >= 5f -> 0.36f
            else -> 0.32f
        }
        return if (ultra) base * 1.5f else base
    }

    /**
     * Per-sample low-pass alpha derived from the actual sample interval [dt] and a time constant
     * [tau]: alpha = 1 - e^(-dt/tau). This keeps the smoothing identical regardless of sensor rate
     * (FASTEST vs GAME), so high-rate gyro doesn't accidentally under-smooth.
     */
    fun alphaForDt(dt: Float, tau: Float): Float {
        if (dt <= 0f || tau <= 0f) return 0f
        return (1f - exp(-dt / tau)).coerceIn(0f, 1f)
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
