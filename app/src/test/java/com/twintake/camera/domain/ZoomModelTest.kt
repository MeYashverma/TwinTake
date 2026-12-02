package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomModelTest {

    private val eps = 1e-3f

    @Test
    fun belowHardwareMaxIsAllHardware() {
        val s = ZoomModel.split(5f, hardwareMin = 0.5f, hardwareMax = 10f)
        assertEquals(5f, s.hardware, eps)
        assertEquals(1f, s.digital, eps)
        assertEquals(1f, s.glCropScale, eps)
    }

    @Test
    fun beyondHardwareMaxSplitsIntoDigital() {
        val s = ZoomModel.split(100f, hardwareMin = 0.5f, hardwareMax = 10f)
        assertEquals(10f, s.hardware, eps)
        assertEquals(10f, s.digital, eps)
        assertEquals(0.1f, s.glCropScale, eps)
    }

    @Test
    fun ultrawideBelowOne() {
        val s = ZoomModel.split(0.5f, hardwareMin = 0.5f, hardwareMax = 10f)
        assertEquals(0.5f, s.hardware, eps)
        assertEquals(1f, s.digital, eps)
    }

    @Test
    fun noUltrawideClampsToOne() {
        val s = ZoomModel.split(0.5f, hardwareMin = 1f, hardwareMax = 8f)
        assertEquals(1f, s.hardware, eps)
        assertEquals(1f, s.digital, eps)
    }

    @Test
    fun legacyDeviceAllDigital() {
        val s = ZoomModel.split(20f, hardwareMin = 1f, hardwareMax = 1f)
        assertEquals(1f, s.hardware, eps)
        assertEquals(20f, s.digital, eps)
    }

    @Test
    fun dialIsLogarithmicAndRoundTrips() {
        val range = ZoomRange(0.5f, 100f)
        assertEquals(0.5f, range.dialToZoom(0f), eps)
        assertEquals(100f, range.dialToZoom(1f), eps)
        // Geometric midpoint of 0.5..100 is sqrt(50) ~ 7.07
        assertEquals(7.071f, range.dialToZoom(0.5f), 0.01f)
        for (z in listOf(0.5f, 1f, 2f, 7f, 15f, 50f, 100f)) {
            assertEquals(z, range.dialToZoom(range.zoomToDial(z)), 0.01f)
        }
    }

    @Test
    fun presetsFilterToRange() {
        assertEquals(listOf(1f, 2f, 5f, 10f, 30f, 100f), ZoomModel.presetsFor(ZoomRange(1f, 100f)))
        assertEquals(listOf(2f, 5f), ZoomModel.presetsFor(ZoomRange(2f, 8f)))
    }

    @Test
    fun pipTrackerThreshold() {
        assertFalse(ZoomModel.showPipTracker(14.9f))
        assertTrue(ZoomModel.showPipTracker(15f))
        assertTrue(ZoomModel.showPipTracker(100f))
    }

    @Test
    fun zoomLockOnlyAboveFiftyWhenEnabled() {
        assertFalse(ZoomModel.zoomLockActive(100f, enabled = false))
        assertFalse(ZoomModel.zoomLockActive(49f, enabled = true))
        assertTrue(ZoomModel.zoomLockActive(50f, enabled = true))
    }

    @Test
    fun sharpenRampsWithZoom() {
        assertEquals(0f, ZoomModel.sharpenStrength(9f), eps)
        assertEquals(0f, ZoomModel.sharpenStrength(10f), eps)
        assertEquals(1f, ZoomModel.sharpenStrength(100f), eps)
        assertTrue(ZoomModel.sharpenStrength(55f) in 0f..1f)
    }

    @Test
    fun outputSharpenHasBaselineFloorAndRampsToFull() {
        // Gentle floor at 1x so the recording is never unsharpened/soft.
        assertEquals(ZoomModel.BASELINE_SHARPEN, ZoomModel.outputSharpen(1f), eps)
        assertEquals(ZoomModel.BASELINE_SHARPEN, ZoomModel.outputSharpen(10f), eps)
        // Full strength at max digital zoom.
        assertEquals(1f, ZoomModel.outputSharpen(100f), eps)
        // Monotonic non-decreasing and always within [baseline, 1].
        var prev = ZoomModel.outputSharpen(1f)
        for (z in listOf(1f, 5f, 10f, 25f, 55f, 80f, 100f)) {
            val v = ZoomModel.outputSharpen(z)
            assertTrue(v in ZoomModel.BASELINE_SHARPEN..1f)
            assertTrue(v >= prev - eps)
            prev = v
        }
    }
}
