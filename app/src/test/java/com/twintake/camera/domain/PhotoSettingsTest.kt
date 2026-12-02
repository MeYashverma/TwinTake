package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoSettingsTest {

    @Test
    fun defaultsAreIndependentAndSafe() {
        val s = PhotoSettings()
        assertEquals(CaptureMode.VIDEO, s.lastMode)   // app keeps its existing video-first launch
        assertEquals(PhotoAspects.BOTH, s.aspects)
        assertEquals(PhotoResolution.MAX, s.resolution)
        assertEquals(PhotoFormat.JPEG, s.format)
        assertEquals(PhotoFlash.OFF, s.flash)
        assertEquals(0, s.timerSeconds)
        assertFalse(s.rawEnabled)
        assertTrue(s.saveToGallery)
        assertTrue(s.keepOriginal)
        assertTrue(s.style.isNeutral)
    }

    @Test
    fun aspectFlagsDriveOutputs() {
        assertTrue(PhotoAspects.BOTH.portrait && PhotoAspects.BOTH.landscape)
        assertTrue(PhotoAspects.PORTRAIT_ONLY.portrait)
        assertFalse(PhotoAspects.PORTRAIT_ONLY.landscape)
        assertFalse(PhotoAspects.LANDSCAPE_ONLY.portrait)
        assertTrue(PhotoAspects.LANDSCAPE_ONLY.landscape)
    }

    @Test
    fun timerOptionsAreOff3_5_10() {
        assertEquals(listOf(0, 3, 5, 10), PhotoSettings.TIMER_OPTIONS)
    }

    @Test
    fun formatExtensionsAreReal() {
        assertEquals("jpg", PhotoFormat.JPEG.ext)
        assertEquals("heic", PhotoFormat.HEIC.ext)
        assertEquals("jpg", PhotoFormat.ULTRA_HDR.ext)   // JPEG_R container is still .jpg
    }

    @Test
    fun styleResolvesFromPresetAndPad() {
        val s = PhotoSettings(stylePresetId = "vibrant")
        assertFalse(s.style.isNeutral)
        assertEquals(PhotographicStyle.resolve("vibrant", 0f, 0f, 0f), s.style)
    }

    @Test
    fun photoSettingsCarryNoVideoFields() {
        // Structural independence: a photo settings change is a copy on PhotoSettings only, so it can
        // never write a video key. Assert the photo manual default matches a fresh ManualState.
        assertEquals(ManualState(), PhotoSettings().manual)
    }
}
