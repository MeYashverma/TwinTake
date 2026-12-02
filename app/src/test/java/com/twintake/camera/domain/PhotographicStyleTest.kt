package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the Photographic Styles grade is bounded, neutral-by-default, and composes predictably. */
class PhotographicStyleTest {

    @Test
    fun neutralIsZero() {
        assertTrue(StyleGrade.NEUTRAL.isNeutral)
        assertTrue(PhotographicStyle.resolve("standard", 0f, 0f, 0f).isNeutral)
    }

    @Test
    fun presetsBounded() {
        for (p in PhotographicStyle.presets) {
            val g = p.grade
            for (v in listOf(g.warmth, g.tint, g.saturation, g.contrast, g.brightness)) {
                assertTrue(v in -1f..1f)
            }
        }
    }

    @Test
    fun monoFullDesaturate() {
        assertEquals(-1f, PhotographicStyle.preset("mono").grade.saturation, 1e-4f)
    }

    @Test
    fun amberIsWarm() {
        assertTrue(PhotographicStyle.preset("amber").grade.warmth > 0f)
        assertTrue(PhotographicStyle.preset("cool").grade.warmth < 0f)
    }

    @Test
    fun padDeltaBoundedAndSigned() {
        val g = PhotographicStyle.padDelta(1f, 1f)
        assertTrue(g.warmth > 0f && g.brightness > 0f)
        val n = PhotographicStyle.padDelta(-1f, -1f)
        assertTrue(n.warmth < 0f && n.brightness < 0f)
        for (v in listOf(g.warmth, g.brightness, g.contrast)) assertTrue(v in -1f..1f)
    }

    @Test
    fun resolveClamps() {
        // Vibrant (sat .45) + full pad + full undertone must stay within [-1,1].
        val g = PhotographicStyle.resolve("vibrant", 1f, 1f, 1f)
        for (v in listOf(g.warmth, g.tint, g.saturation, g.contrast, g.brightness)) assertTrue(v in -1f..1f)
    }

    @Test
    fun undertoneMapsToWarmth() {
        assertTrue(PhotographicStyle.undertoneDelta(1f).warmth > 0f)
        assertTrue(PhotographicStyle.undertoneDelta(-1f).warmth < 0f)
        assertEquals(0f, PhotographicStyle.undertoneDelta(0f).warmth, 1e-4f)
    }

    @Test
    fun unknownPresetFallsBackToStandard() {
        assertEquals("standard", PhotographicStyle.preset("nope").id)
    }
}
