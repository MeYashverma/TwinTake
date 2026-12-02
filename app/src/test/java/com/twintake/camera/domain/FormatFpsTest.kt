package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatFpsTest {

    @Test
    fun hd60KeptWhenSupported() {
        val caps = FormatCapabilities(supports4k = true, supports4k60 = true, supports1080p60 = true)
        val r = FormatSelection.resolve(FormatRequest(Resolution.HD, Resolution.HD, 60), caps)
        assertEquals(60, r.fps)
        assertTrue(r.notes.isEmpty())
    }

    @Test
    fun hd60FallsBackTo30WhenUnsupported() {
        val caps = FormatCapabilities(supports4k = true, supports4k60 = false, supports1080p60 = false)
        val r = FormatSelection.resolve(FormatRequest(Resolution.HD, Resolution.HD, 60), caps)
        assertEquals(30, r.fps)
        assertTrue(r.notes.any { it.contains("60fps") })
    }

    @Test
    fun fourK60FallsBackWhenOnly4k30() {
        val caps = FormatCapabilities(supports4k = true, supports4k60 = false, supports1080p60 = true)
        val r = FormatSelection.resolve(FormatRequest(Resolution.UHD4K, Resolution.HD, 60), caps)
        assertEquals(30, r.fps) // any4k -> needs 4k60
        assertTrue(r.notes.any { it.contains("4K 60fps") })
    }

    @Test
    fun fourK60KeptWhenSupported() {
        val caps = FormatCapabilities(supports4k = true, supports4k60 = true, supports1080p60 = true)
        val r = FormatSelection.resolve(FormatRequest(Resolution.UHD4K, Resolution.UHD4K, 60), caps)
        assertEquals(60, r.fps)
    }

    @Test
    fun concurrentCapsFps() {
        val caps = FormatCapabilities(concurrentFrontBack = true, concurrentMaxFps = 30, supports1080p60 = true)
        val r = FormatSelection.resolve(FormatRequest(Resolution.HD, Resolution.HD, 60, LensMode.FRONT_BACK), caps)
        assertEquals(30, r.fps)
        assertEquals(LensMode.FRONT_BACK, r.lensMode)
    }

    @Test
    fun unsupportedOptionsAreDisabledWithReasons() {
        val caps = FormatCapabilities(supports4k = false, supports4k60 = false, supports1080p60 = false, concurrentFrontBack = false)
        val d = FormatSelection.disabledOptions(caps)
        assertTrue(d.containsKey("4k"))
        assertTrue(d.containsKey("hd60"))
        assertTrue(d.containsKey("frontback"))
    }
}
