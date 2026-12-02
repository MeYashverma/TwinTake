package com.twintake.camera.domain

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Manual-control state and the pure mappings applied to Camera2 capture requests.
 * ISO/shutter null = auto. Setting either switches AE off (Camera2 requires both in manual mode),
 * so the engine seeds the other from the last capture result before applying.
 */
data class ManualState(
    val ev: Float = 0f,            // stops, -3..+3
    val tempK: Int = WhiteBalance.TEMP_NEUTRAL,
    val tint: Int = 0,
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val blur: Float = 0f,          // 0..1 cinematic lens-blur strength
    val focusMf: Boolean = false,  // false = autofocus, true = manual focus distance
    val focusProgress: Float = 1f, // 0 = nearest, 1 = infinity (only used when focusMf)
) {
    val isManualExposure: Boolean get() = iso != null || shutterNs != null
    val isManualWb: Boolean get() = !WhiteBalance.isNeutral(tempK, tint)
    val isDefault: Boolean get() = this == ManualState()

    companion object {
        const val EV_MIN = -3f
        const val EV_MAX = 3f
        const val BLUR_MAX = 1f
    }
}

object ManualMapping {

    /** Shutter can never exceed the frame period at the target fps (or fps collapses). */
    fun capShutterToFramePeriod(shutterNs: Long, fps: Int): Long {
        val period = 1_000_000_000L / fps
        return shutterNs.coerceAtMost(period)
    }

    /** EV stops -> AE compensation steps, clamped to the device range. */
    fun evToCompensation(ev: Float, stepNumerator: Int, stepDenominator: Int, minSteps: Int, maxSteps: Int): Int {
        if (stepDenominator == 0) return 0
        val step = stepNumerator.toFloat() / stepDenominator
        if (step <= 0f) return 0
        return (ev / step).roundToInt().coerceIn(minSteps, maxSteps)
    }

    /** In manual exposure mode EV scales the shutter (ISO stays where the user put it). */
    fun applyEvToShutter(baseShutterNs: Long, ev: Float, minNs: Long, maxNs: Long): Long {
        val scaled = baseShutterNs.toDouble() * 2.0.pow(ev.toDouble())
        return scaled.toLong().coerceIn(minNs, maxNs)
    }

    fun clampIso(iso: Int, min: Int, max: Int): Int = iso.coerceIn(min, max)

    /** Human-readable shutter: 1/1000, 1/60, 1/4, 2s ... */
    fun formatShutter(ns: Long): String {
        if (ns <= 0) return "auto"
        val seconds = ns / 1_000_000_000.0
        return if (seconds >= 1.0) {
            val s = if (seconds == seconds.toLong().toDouble()) "${seconds.toLong()}" else String.format("%.1f", seconds)
            "${s}s"
        } else {
            val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/$denom"
        }
    }

    fun formatEv(ev: Float): String = when {
        ev > 0 -> "+${trim(ev)}"
        else -> trim(ev)
    }

    private fun trim(v: Float): String =
        if (v == v.toInt().toFloat()) v.toInt().toString() else String.format("%.1f", v)
}

/**
 * Manual-focus mapping. LENS_FOCUS_DISTANCE is in diopters: 0 = infinity (far), and the lens's
 * LENS_INFO_MINIMUM_FOCUS_DISTANCE = the closest it can focus (near). We expose a 0..1 progress where
 * 0 = near and 1 = far, mapped linearly in diopter space so the dial feels even across the focus range.
 * Never offered when minFocusDistance == 0 (fixed-focus lens).
 */
object FocusMapping {
    fun diopters(progress: Float, minFocusDistance: Float): Float {
        if (minFocusDistance <= 0f) return 0f
        return ((1f - progress.coerceIn(0f, 1f)) * minFocusDistance).coerceIn(0f, minFocusDistance)
    }

    fun label(progress: Float): String = when {
        progress >= 0.98f -> "∞"
        progress <= 0.02f -> "Near"
        else -> "${(progress * 100).roundToInt()}%"
    }
}
