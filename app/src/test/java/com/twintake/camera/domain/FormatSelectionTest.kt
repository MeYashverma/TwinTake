package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatSelectionTest {

    private val fullCaps = FormatCapabilities(
        supports4k = true, supports4k60 = true, supports1080p60 = true,
        concurrentFrontBack = true, concurrentMaxFps = 30,
    )

    @Test
    fun fullCapsPassThrough() {
        val r = FormatSelection.resolve(
            FormatRequest(Resolution.UHD4K, Resolution.UHD4K, 60, LensMode.SINGLE), fullCaps,
        )
        assertEquals(Resolution.UHD4K, r.portrait)
        assertEquals(Resolution.UHD4K, r.landscape)
        assertEquals(60, r.fps)
        assertTrue(r.notes.isEmpty())
        assertTrue(r.dualFile)
    }

    @Test
    fun landscapeOffIsSingleFile() {
        val r = FormatSelection.resolve(FormatRequest(landscape = null), fullCaps)
        assertNull(r.landscape)
        assertTrue(!r.dualFile)
    }

    @Test
    fun no4kDowngradesBothWithReason() {
        // No 4K but 1080p60 exists -> HD keeps 60fps (best valid fps is preserved).
        val caps = fullCaps.copy(supports4k = false, supports4k60 = false)
        val r = FormatSelection.resolve(
            FormatRequest(Resolution.UHD4K, Resolution.UHD4K, 60), caps,
        )
        assertEquals(Resolution.HD, r.portrait)
        assertEquals(Resolution.HD, r.landscape)
        assertEquals(60, r.fps)
        assertTrue(r.notes.isNotEmpty())
    }

    @Test
    fun no4kAndNo60DropsToFps30() {
        val caps = FormatCapabilities(supports1080p60 = false)
        val r = FormatSelection.resolve(FormatRequest(Resolution.UHD4K, Resolution.UHD4K, 60), caps)
        assertEquals(Resolution.HD, r.portrait)
        assertEquals(30, r.fps)
    }

    @Test
    fun no4k60KeepsResolutionDropsFps() {
        val caps = fullCaps.copy(supports4k60 = false)
        val r = FormatSelection.resolve(FormatRequest(Resolution.UHD4K, Resolution.HD, 60), caps)
        assertEquals(Resolution.UHD4K, r.portrait)
        assertEquals(30, r.fps)
        assertTrue(r.notes.any { it.contains("30fps") })
    }

    @Test
    fun concurrentForcesHd30() {
        val r = FormatSelection.resolve(
            FormatRequest(Resolution.UHD4K, Resolution.UHD4K, 60, LensMode.FRONT_BACK), fullCaps,
        )
        assertEquals(LensMode.FRONT_BACK, r.lensMode)
        assertEquals(Resolution.HD, r.portrait)
        assertEquals(Resolution.HD, r.landscape)
        assertEquals(30, r.fps)
        assertTrue(r.notes.isNotEmpty())
    }

    @Test
    fun concurrentAlwaysRecordsBothEvenIfLandscapeOff() {
        val r = FormatSelection.resolve(
            FormatRequest(landscape = null, lensMode = LensMode.FRONT_BACK), fullCaps,
        )
        assertEquals(LensMode.FRONT_BACK, r.lensMode)
        assertEquals(Resolution.HD, r.portrait)
        assertEquals(Resolution.HD, r.landscape)
        assertTrue(r.dualFile)
    }

    @Test
    fun concurrentUnsupportedFallsBackToSingle() {
        val caps = fullCaps.copy(concurrentFrontBack = false)
        val r = FormatSelection.resolve(FormatRequest(lensMode = LensMode.FRONT_BACK), caps)
        assertEquals(LensMode.SINGLE, r.lensMode)
        assertTrue(r.notes.any { it.contains("Front/Back") })
    }

    @Test
    fun independentResolutionTiers() {
        val r = FormatSelection.resolve(FormatRequest(Resolution.UHD4K, Resolution.HD, 30), fullCaps)
        assertEquals(Resolution.UHD4K, r.portrait)
        assertEquals(Resolution.HD, r.landscape)
    }

    @Test
    fun disabledOptionsExplained() {
        val d = FormatSelection.disabledOptions(FormatCapabilities())
        assertTrue(d.containsKey("4k"))
        assertTrue(d.containsKey("frontback"))
        assertTrue(d.values.all { it.isNotBlank() })
    }
}
