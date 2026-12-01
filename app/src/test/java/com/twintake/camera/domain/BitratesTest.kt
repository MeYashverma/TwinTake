package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitratesTest {

    @Test
    fun hevcIsCheaperThanAvc() {
        val avc = Bitrates.videoBps(Resolution.UHD4K, 30, hevc = false)
        val hevc = Bitrates.videoBps(Resolution.UHD4K, 30, hevc = true)
        assertTrue(hevc < avc)
        assertEquals((avc * 0.65f).toInt(), hevc)
    }

    @Test
    fun bitrateScalesWithResolutionAndFps() {
        assertTrue(Bitrates.videoBps(Resolution.UHD4K, 30, false) > Bitrates.videoBps(Resolution.HD, 30, false))
        assertTrue(Bitrates.videoBps(Resolution.HD, 60, false) > Bitrates.videoBps(Resolution.HD, 30, false))
        assertTrue(Bitrates.videoBps(Resolution.HD, 30, false) > Bitrates.videoBps(Resolution.HD, 24, false))
    }

    @Test
    fun dualFileSumsBothVideosPlusAudio() {
        val p = Bitrates.videoBps(Resolution.HD, 30, true)
        val l = Bitrates.videoBps(Resolution.HD, 30, true)
        val total = Bitrates.totalBps(Resolution.HD, Resolution.HD, 30, hevc = true, audio = true)
        assertEquals(p + l + Bitrates.AUDIO_BPS, total)
    }

    @Test
    fun singleFileSkipsLandscape() {
        val total = Bitrates.totalBps(Resolution.HD, null, 30, hevc = true, audio = true)
        assertEquals(Bitrates.videoBps(Resolution.HD, 30, true) + Bitrates.AUDIO_BPS, total)
    }

    @Test
    fun timelapseHasNoAudio() {
        val total = Bitrates.totalBps(Resolution.HD, Resolution.HD, 30, hevc = true, audio = false)
        assertEquals(2 * Bitrates.videoBps(Resolution.HD, 30, true), total)
    }

    @Test
    fun storageEstimateIsSane() {
        // 64 GB free, dual HD30 HEVC (~15.8 Mbps total) -> roughly 8-9 hours.
        val secs = Bitrates.remainingSeconds(64L * 1024 * 1024 * 1024, Resolution.HD, Resolution.HD, 30, true, true)
        val hours = secs / 3600.0
        assertTrue("expected ~8-9h, got $hours", hours in 7.0..10.0)
    }

    @Test
    fun zeroFreeIsZeroTime() {
        assertEquals(0, Bitrates.remainingSeconds(0, Resolution.HD, Resolution.HD, 30, true, true))
    }
}
