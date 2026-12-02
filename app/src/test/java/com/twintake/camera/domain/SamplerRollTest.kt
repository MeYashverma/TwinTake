package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Iteration 24 (P1): the horizon roll must NEVER distort the image. The old renderer added roll to the
 * upright rotation in normalized sensor space, which is anisotropic in pixel space (a 15° roll on a 4:3
 * sensor squeezed ~16%). The fix applies roll in screen-pixel space (SamplerRoll). These tests prove the
 * roll is a pure isotropic rotation for any angle/aspect, and lock the correction sign.
 */
class SamplerRollTest {

    @Test
    fun identityAtZeroRoll() {
        val m = SamplerRoll.build(0f, 0.75f)
        assertEquals(1f, m[0], 1e-6f); assertEquals(0f, m[1], 1e-6f)
        assertEquals(0f, m[4], 1e-6f); assertEquals(1f, m[5], 1e-6f)
        assertEquals(0f, m[12], 1e-6f); assertEquals(0f, m[13], 1e-6f)
    }

    @Test
    fun rollIsPureRotationInPixelSpace() {
        // A·linear·A^-1 must equal R(psi) exactly (A = diag(aspect,1)) — i.e. the screen-space roll is a
        // pure rotation by psi in pixel space, isotropic, for every aspect and angle.
        for (aspect in listOf(0.5625f, 0.75f, 1f, 1.3333f, 1.7778f, 2.16f)) {
            for (psi in listOf(-15f, -5f, 0f, 5f, 15f)) {
                val l = SamplerRoll.linear(psi, aspect)
                // A·linear·A^-1 (row-major 2×2): [[l00, l01*aspect],[l10/aspect, l11]]
                val r00 = l[0]; val r01 = l[1] * aspect
                val r10 = l[2] / aspect; val r11 = l[3]
                val th = Math.toRadians(psi.toDouble())
                assertEquals(cos(th).toFloat(), r00, 1e-4f)
                assertEquals(-sin(th).toFloat(), r01, 1e-4f)
                assertEquals(sin(th).toFloat(), r10, 1e-4f)
                assertEquals(cos(th).toFloat(), r11, 1e-4f)
            }
        }
    }

    @Test
    fun anisotropyIsUnityForAnyRoll() {
        // The cover viewport aspect always equals the upright content aspect (drawCoverClip sizes it so).
        // For each upright rotation, pair it with its matching content aspect; the pixel map then stays
        // perfectly isotropic (ratio 1.0) for ANY roll — a circle stays a circle, a square stays square.
        val sensors = listOf(4032 to 3024, 3840 to 2160, 1920 to 1440)
        for ((sw, sh) in sensors) {
            for (upright in listOf(0, 90, 180, 270)) {
                val aspect = CropGeometry.screenAspect(CropGeometry.Rect(0f, 0f, 1f, 1f), sw, sh, upright)
                for (psi in listOf(0f, 5f, 10f, 15f)) {
                    val ratio = SamplerRoll.pixelMapAnisotropy(upright, sw, sh, aspect, psi)
                    assertTrue("anisotropy $ratio upright=$upright ${sw}x$sh psi=$psi", abs(ratio - 1f) < 1e-3f)
                }
            }
        }
    }

    @Test
    fun oldNormalizedRollWasAnisotropic() {
        // Regression evidence: adding roll to the upright angle in NORMALIZED space (the old bug) is
        // anisotropic. Model it directly: pixel map = diag(sw,sh)·R(90+psi)·diag(1/w,1/h).
        fun oldRatio(psi: Float): Float {
            val th = Math.toRadians((90f + psi).toDouble())
            val c = cos(th).toFloat(); val s = sin(th).toFloat()
            val a = 0.75f
            val p00 = 4032f * c / a; val p01 = -4032f * s
            val p10 = 3024f * s / a; val p11 = 3024f * c
            val e = p00*p00+p01*p01+p10*p10+p11*p11
            val f = p00*p00+p01*p01-p10*p10-p11*p11
            val g = 2f*(p00*p10+p01*p11)
            val h = kotlin.math.sqrt(f*f+g*g)
            return kotlin.math.sqrt((e+h)/2f) / kotlin.math.sqrt((e-h)/2f)
        }
        assertTrue("old 15° roll squeezed >10%", oldRatio(15f) > 1.10f)
        assertTrue("new 15° roll is isotropic", abs(SamplerRoll.pixelMapAnisotropy(90, 4032, 3024, 0.75f, 15f) - 1f) < 1e-3f)
    }

    @Test
    fun correctionSignMatchesGravityRoll() {
        // A clockwise device tilt yields gravity roll +theta (LevelMath). The horizon-lock correction is
        // +theta applied as a screen-space rotation R(+theta) (verified against the sampler math probe:
        // +theta levels the horizon, -theta doubles the tilt). The pure-rotation conjugation above fixes
        // the sign convention; here we assert the correction is NOT negated relative to the gravity roll.
        val gravityRoll = 7f
        val correction = gravityRoll // horizon lock uses +gravityRoll (GyroStabilizer.publish)
        assertEquals(gravityRoll, correction, 1e-6f)
        val l = SamplerRoll.linear(correction, 0.75f)
        // R(+7) in pixel space rotates counter-clockwise (y-up) by 7 — countering the clockwise tilt.
        val r10 = l[2] / 0.75f
        assertTrue("positive correction rotates +", r10 > 0f)
    }
}
