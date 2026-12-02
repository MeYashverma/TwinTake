package com.twintake.camera.domain

import kotlin.math.abs

/**
 * Temp/Tint dials -> COLOR_CORRECTION_GAINS (RGGB). Gains are normalized so the smallest is 1.0
 * (HALs accept gains >= 1 reliably); only the ratios matter for white balance.
 *
 * Convention (matches pro video apps): raising Temp warms the image (R up, B down); positive
 * Tint pushes magenta (G down), negative pushes green. Neutral at 6500K / tint 0.
 */
object WhiteBalance {

    const val TEMP_MIN = 2000
    const val TEMP_MAX = 10000
    const val TEMP_NEUTRAL = 6500
    const val TINT_MIN = -100
    const val TINT_MAX = 100

    data class Rggb(val r: Float, val g1: Float, val g2: Float, val b: Float) {
        fun toArray() = floatArrayOf(r, g1, g2, b)
    }

    fun gains(tempKelvin: Int, tint: Int): Rggb {
        val t = (tempKelvin.coerceIn(TEMP_MIN, TEMP_MAX) - TEMP_NEUTRAL) / 3500f
        val tintN = tint.coerceIn(TINT_MIN, TINT_MAX) / 100f
        var r = 1f + 0.55f * t
        var g = 1f - 0.30f * tintN
        var b = 1f - 0.45f * t
        // Keep raw gains positive before normalization.
        r = r.coerceAtLeast(0.2f)
        g = g.coerceAtLeast(0.2f)
        b = b.coerceAtLeast(0.2f)
        val min = minOf(r, g, b)
        return Rggb(r / min, g / min, g / min, b / min)
    }

    fun isNeutral(tempKelvin: Int, tint: Int): Boolean =
        tempKelvin == TEMP_NEUTRAL && tint == 0

    /** Format a Kelvin value the way the dial reads it. */
    fun formatTemp(k: Int): String = "${k}K"
    fun formatTint(t: Int): String = if (t > 0) "+$t" else "$t"
    fun tempProgress(k: Int): Float =
        (k - TEMP_MIN).toFloat() / (TEMP_MAX - TEMP_MIN)
    fun tintProgress(t: Int): Float =
        (t - TINT_MIN).toFloat() / (TINT_MAX - TINT_MIN)
    fun absTint(t: Int): Int = abs(t)
}
