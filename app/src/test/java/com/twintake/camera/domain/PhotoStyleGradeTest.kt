package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the CPU photo grade exactly mirrors the GL shader (WYSIWYG parity). */
class PhotoStyleGradeTest {

    private val eps = 1e-4f

    @Test
    fun neutralIsIdentity() {
        val (r, g, b) = StyleGrade.NEUTRAL.applyRgb(0.2f, 0.4f, 0.6f)
        assertEquals(0.2f, r, eps); assertEquals(0.4f, g, eps); assertEquals(0.6f, b, eps)
    }

    @Test
    fun warmthRaisesRedLowersBlue() {
        val (r, g, b) = StyleGrade(warmth = 0.5f).applyRgb(0.5f, 0.5f, 0.5f)
        // r = 0.5*(1+0.5*0.18) = 0.545 ; b = 0.5*(1-0.09) = 0.455 ; g unchanged at 0.5.
        assertEquals(0.545f, r, eps)
        assertEquals(0.455f, b, eps)
        assertEquals(0.5f, g, eps)
    }

    @Test
    fun monoCollapsesToLuma() {
        val (r, g, b) = StyleGrade(saturation = -1f).applyRgb(0.8f, 0.2f, 0.4f)
        val luma = 0.299f * 0.8f + 0.587f * 0.2f + 0.114f * 0.4f
        assertEquals(luma, r, eps); assertEquals(luma, g, eps); assertEquals(luma, b, eps)
    }

    @Test
    fun brightnessLightens() {
        val (r, _, _) = StyleGrade(brightness = 1f).applyRgb(0.5f, 0.5f, 0.5f)
        assertEquals(0.75f, r, eps)   // 0.5 + 1*0.25
    }

    @Test
    fun contrastPunchesMidtones() {
        // contrast +1 -> factor 1.5 about 0.5: 0.75 -> (0.25*1.5)+0.5 = 0.875.
        val (r, _, _) = StyleGrade(contrast = 1f).applyRgb(0.75f, 0.75f, 0.75f)
        assertEquals(0.875f, r, eps)
    }

    @Test
    fun outputClampedToUnitRange() {
        val (r, g, b) = StyleGrade(brightness = 1f).applyRgb(1f, 1f, 1f)
        assertTrue(r <= 1f && g <= 1f && b <= 1f)
        val (r2, g2, b2) = StyleGrade(brightness = -1f, contrast = 1f).applyRgb(0f, 0f, 0f)
        assertTrue(r2 >= 0f && g2 >= 0f && b2 >= 0f)
    }

    @Test
    fun pixelArrayGradeMatchesScalarGrade() {
        val grade = StyleGrade(warmth = 0.4f, tint = -0.2f, saturation = 0.3f, contrast = 0.2f, brightness = 0.1f)
        val samples = intArrayOf(0xFF804020.toInt(), 0xFF10C0F0.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val pixels = samples.copyOf()
        grade.applyToPixels(pixels)
        for (i in samples.indices) {
            val c = samples[i]
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val (er, eg, eb) = grade.applyRgb(r, g, b)
            val pc = pixels[i]
            assertEquals((er * 255f + 0.5f).toInt(), (pc ushr 16) and 0xFF)
            assertEquals((eg * 255f + 0.5f).toInt(), (pc ushr 8) and 0xFF)
            assertEquals((eb * 255f + 0.5f).toInt(), pc and 0xFF)
            assertEquals("alpha preserved", (c ushr 24) and 0xFF, (pc ushr 24) and 0xFF)
        }
    }

    @Test
    fun neutralPixelGradeIsNoOp() {
        val pixels = intArrayOf(0xFF123456.toInt(), 0xFFABCDEF.toInt())
        val copy = pixels.copyOf()
        StyleGrade.NEUTRAL.applyToPixels(pixels)
        assertTrue(pixels.contentEquals(copy))
    }

    @Test
    fun tintShiftsGreenAndMagenta() {
        val (r, g, b) = StyleGrade(tint = 0.5f).applyRgb(0.5f, 0.5f, 0.5f)
        // g = 0.5*(1+0.5*0.12)=0.53 ; r=b=0.5*(1-0.5*0.06)=0.485.
        assertEquals(0.53f, g, eps)
        assertEquals(0.485f, r, eps)
        assertEquals(0.485f, b, eps)
    }
}
