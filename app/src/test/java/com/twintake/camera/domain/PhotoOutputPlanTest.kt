package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoOutputPlanTest {

    private val utc = java.util.TimeZone.getTimeZone("UTC")

    private fun plan(
        aspects: PhotoAspects = PhotoAspects.BOTH,
        format: PhotoFormat = PhotoFormat.JPEG,
        raw: Boolean = false,
        keepOriginal: Boolean = true,
        style: StyleGrade = StyleGrade.NEUTRAL,
        withDateTime: Boolean = false,
    ) = PhotoOutputPlanner.plan("My Project", 1, aspects, format, raw, keepOriginal, style, withDateTime, 0L, utc)

    @Test
    fun bothProducesPortraitAndLandscapeFromOneTake() {
        val p = plan()
        assertEquals(2, p.outputs.size)
        assertTrue(p.hasPortrait); assertTrue(p.hasLandscape)
        assertEquals(1, p.takeNumber)   // one shared take number
        assertEquals("TT_My_Project_001_P.jpg", p.outputs.first { it.portrait }.fileName)
        assertEquals("TT_My_Project_001_L.jpg", p.outputs.first { !it.portrait }.fileName)
    }

    @Test
    fun portraitOnlyProducesOneFile() {
        val p = plan(aspects = PhotoAspects.PORTRAIT_ONLY)
        assertEquals(1, p.outputs.size)
        assertTrue(p.hasPortrait); assertFalse(p.hasLandscape)
    }

    @Test
    fun landscapeOnlyProducesOneFile() {
        val p = plan(aspects = PhotoAspects.LANDSCAPE_ONLY)
        assertEquals(1, p.outputs.size)
        assertFalse(p.hasPortrait); assertTrue(p.hasLandscape)
    }

    @Test
    fun rawAddsDngNamedFullFrame() {
        val p = plan(raw = true)
        assertEquals("TT_My_Project_001_RAW.dng", p.rawFileName)
    }

    @Test
    fun noRawByDefault() {
        assertNull(plan().rawFileName)
    }

    @Test
    fun neutralStyleDoesNotKeepSeparateOriginal() {
        assertFalse(plan(style = StyleGrade.NEUTRAL, keepOriginal = true).keepOriginal)
    }

    @Test
    fun styledCaptureKeepsOriginalWhenRequested() {
        assertTrue(plan(style = StyleGrade(warmth = 0.5f), keepOriginal = true).keepOriginal)
        assertFalse(plan(style = StyleGrade(warmth = 0.5f), keepOriginal = false).keepOriginal)
    }

    @Test
    fun heicUsesHeicExtension() {
        val p = plan(format = PhotoFormat.HEIC)
        assertTrue(p.outputs.all { it.fileName.endsWith(".heic") })
    }

    @Test
    fun timestampIncludedWhenRequested() {
        val p = plan(withDateTime = true)
        assertEquals("19700101_000000", p.timestamp)
        assertEquals("TT_My_Project_001_P_19700101_000000.jpg", p.outputs.first { it.portrait }.fileName)
    }
}
