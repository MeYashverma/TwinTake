package com.twintake.camera.domain

import kotlin.math.cos
import kotlin.math.sin

/**
 * Horizon-roll applied in SCREEN space so it never distorts the image (Iteration 24, P1).
 *
 * Root cause of the squeeze: the old renderer added the horizon roll to the upright rotation in
 * NORMALIZED sensor texture space (wc = hc). Because the sensor is non-square (e.g. 4:3) and the cover
 * viewport aspect is fixed to the upright content, a roll in normalized space is anisotropic in pixel
 * space — a 15° roll on a 4:3 sensor squeezed the image ~16% (a square became a rectangle).
 *
 * Fix: rotate the output quad in screen-PIXEL space, where pixels are square. With the viewport
 * A = diag(w, h), the roll is the conjugation A⁻¹·R(ψ)·A. The screen→texture pixel map then factors as
 * `[upright-only isotropic map] · R(ψ)` — a pure rotation times a uniform scale — so it is isotropic for
 * ANY ψ (verified: singular-value ratio exactly 1.0). The upright rotation stays in the proven
 * texture-space path; only the roll moves here.
 *
 * Sign: ψ = +gravityRoll (the display-remapped gravity-projected roll) levels the horizon; −gravityRoll
 * doubles the tilt. Positive ψ rotates the displayed image to counter a clockwise device tilt.
 */
object SamplerRoll {

    /**
     * Column-major 4×4 matrix (android.opengl.Matrix convention) that rotates the unit output quad about
     * its center (0.5, 0.5) by [psiDeg] in screen-pixel space, given the viewport [aspect] = width/height.
     * Identity when psiDeg == 0. Multiply onto the quad BEFORE the upright texture transform.
     */
    fun build(psiDeg: Float, aspect: Float): FloatArray {
        val a = if (aspect > 0f) aspect else 1f
        val th = Math.toRadians(psiDeg.toDouble())
        val c = cos(th).toFloat()
        val s = sin(th).toFloat()
        // 2×2 (row-major): [[c, -s/a], [s*a, c]] about center 0.5.
        val m = FloatArray(16)
        m[0] = c
        m[1] = s * a
        m[4] = -s / a
        m[5] = c
        m[10] = 1f
        m[12] = 0.5f - 0.5f * c + 0.5f * s / a
        m[13] = 0.5f - 0.5f * s * a - 0.5f * c
        m[15] = 1f
        return m
    }

    /** The 2×2 linear part (row-major [m00, m01, m10, m11]) — for pure-math isotropy tests. */
    fun linear(psiDeg: Float, aspect: Float): FloatArray {
        val a = if (aspect > 0f) aspect else 1f
        val th = Math.toRadians(psiDeg.toDouble())
        val c = cos(th).toFloat()
        val s = sin(th).toFloat()
        return floatArrayOf(c, -s / a, s * a, c)
    }

    /**
     * Singular-value ratio of the screen→texture PIXEL map for an upright rotation [uprightDeg] (90/270
     * swap axes), sensor [sensorW]×[sensorH], viewport [aspect], and screen-space roll [psiDeg].
     * 1.0 = perfectly isotropic (a circle stays a circle). Used by tests to prove the roll never squeezes.
     */
    fun pixelMapAnisotropy(
        uprightDeg: Int, sensorW: Int, sensorH: Int, aspect: Float, psiDeg: Float,
    ): Float {
        val a = if (aspect > 0f) aspect else 1f
        val th = Math.toRadians(uprightDeg.toDouble())
        val cu = cos(th).toFloat(); val su = sin(th).toFloat()
        // Upright texture-space 2×2 with wc = hc = 1 (normalized): [[cu, -su], [su, cu]].
        val r = linear(psiDeg, a)
        // Combined normalized map upright · roll (row-major 2×2 multiply).
        val m00 = cu * r[0] - su * r[2]
        val m01 = cu * r[1] - su * r[3]
        val m10 = su * r[0] + cu * r[2]
        val m11 = su * r[1] + cu * r[3]
        // Pixel map = diag(sensorW, sensorH) · M · diag(1/w, 1/h), w = a·h, h = 1.
        val p00 = sensorW * m00 / a
        val p01 = sensorW * m01
        val p10 = sensorH * m10 / a
        val p11 = sensorH * m11
        // Singular values of [[p00,p01],[p10,p11]].
        val e = p00 * p00 + p01 * p01 + p10 * p10 + p11 * p11
        val f = p00 * p00 + p01 * p01 - p10 * p10 - p11 * p11
        val g = 2f * (p00 * p10 + p01 * p11)
        val h = kotlin.math.sqrt(f * f + g * g)
        val s1 = kotlin.math.sqrt((e + h) / 2f)
        val s2 = kotlin.math.sqrt((e - h) / 2f)
        return if (s2 > 1e-6f) s1 / s2 else 1f
    }
}
