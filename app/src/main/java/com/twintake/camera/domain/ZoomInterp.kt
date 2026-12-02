package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.exp

/**
 * Frame-rate-independent zoom smoothing (P3, Iteration 23). The render zoom eases toward the UI target
 * with an exponential low-pass whose alpha is derived from the ACTUAL elapsed time, so the easing speed
 * is identical whether the loop runs at 60 Hz, 30 Hz, or stalls briefly — removing the timing-dependent
 * jitter of a fixed per-tick factor. This is the RENDER zoom; the hardware zoom is coalesced separately.
 */
object ZoomInterp {
    /** Time constant (seconds). ~0.06 s matches the previous 0.25-per-60Hz-frame feel but is dt-aware. */
    const val DEFAULT_TAU = 0.06f

    fun step(current: Float, target: Float, dtSeconds: Float, tau: Float = DEFAULT_TAU): Float {
        if (tau <= 0f || dtSeconds <= 0f) return target
        val alpha = 1f - exp((-dtSeconds / tau).toDouble()).toFloat()
        val next = current + (target - current) * alpha
        return if (abs(next - target) < 0.0005f) target else next
    }
}

/**
 * Rate-limits Camera2 hardware-zoom (CONTROL_ZOOM_RATIO / crop-region) updates so a fast drag never
 * floods setRepeatingRequest (the primary zoom-jitter source). Latest-value-wins with a minimum interval
 * and an epsilon dead-band; the final settled value is always pushed once it is stable. Pure + testable.
 */
class HardwareZoomThrottle(
    private val minIntervalMs: Long = 33L,   // ~30 Hz ceiling for repeating-request zoom updates
    private val epsilon: Float = 0.008f,
) {
    private var lastPushed = Float.NaN
    private var lastTimeMs = Long.MIN_VALUE

    /** True when [value] should be sent to the camera now. Records the push when it returns true. */
    fun shouldPush(value: Float, nowMs: Long): Boolean {
        if (lastPushed.isNaN()) { lastPushed = value; lastTimeMs = nowMs; return true }
        if (abs(value - lastPushed) < epsilon) return false
        if (nowMs - lastTimeMs < minIntervalMs) return false
        lastPushed = value; lastTimeMs = nowMs; return true
    }

    /** Force the next [shouldPush] to pass (e.g. after a camera reopen or preset settle). */
    fun reset() { lastPushed = Float.NaN; lastTimeMs = Long.MIN_VALUE }

    val lastValue: Float get() = lastPushed
}
