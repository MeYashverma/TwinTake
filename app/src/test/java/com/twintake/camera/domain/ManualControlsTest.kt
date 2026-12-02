package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualControlsTest {

    @Test
    fun shutterCappedToFramePeriod() {
        val period30 = 1_000_000_000L / 30
        assertEquals(period30, ManualMapping.capShutterToFramePeriod(100_000_000L, 30))
        assertEquals(10_000_000L, ManualMapping.capShutterToFramePeriod(10_000_000L, 30))
        val period60 = 1_000_000_000L / 60
        assertEquals(period60, ManualMapping.capShutterToFramePeriod(period30, 60))
    }

    @Test
    fun evToCompensationSteps() {
        // 1/3 EV steps, range -6..+6 steps
        assertEquals(3, ManualMapping.evToCompensation(1f, 1, 3, -6, 6))
        assertEquals(-3, ManualMapping.evToCompensation(-1f, 1, 3, -6, 6))
        assertEquals(6, ManualMapping.evToCompensation(3f, 1, 3, -6, 6)) // clamped
        assertEquals(0, ManualMapping.evToCompensation(1f, 0, 3, -6, 6)) // zero step guard
    }

    @Test
    fun evScalesShutterByStops() {
        val base = 10_000_000L // 1/100
        assertEquals(20_000_000L, ManualMapping.applyEvToShutter(base, 1f, 1_000L, 1_000_000_000L))
        assertEquals(5_000_000L, ManualMapping.applyEvToShutter(base, -1f, 1_000L, 1_000_000_000L))
        assertEquals(80_000_000L, ManualMapping.applyEvToShutter(base, 3f, 1_000L, 1_000_000_000L))
        // +3 stops on 1/5 exceeds the 1s ceiling -> clamped.
        assertEquals(1_000_000_000L, ManualMapping.applyEvToShutter(200_000_000L, 3f, 1_000L, 1_000_000_000L))
    }

    @Test
    fun isoClamped() {
        assertEquals(100, ManualMapping.clampIso(50, 100, 3200))
        assertEquals(3200, ManualMapping.clampIso(6400, 100, 3200))
        assertEquals(800, ManualMapping.clampIso(800, 100, 3200))
    }

    @Test
    fun shutterFormatting() {
        assertEquals("1/1000", ManualMapping.formatShutter(1_000_000L))
        assertEquals("1/60", ManualMapping.formatShutter(16_666_667L))
        assertEquals("1/4", ManualMapping.formatShutter(250_000_000L))
        assertEquals("2s", ManualMapping.formatShutter(2_000_000_000L))
        assertEquals("auto", ManualMapping.formatShutter(0))
    }

    @Test
    fun evFormatting() {
        assertEquals("+1", ManualMapping.formatEv(1f))
        assertEquals("-0.5", ManualMapping.formatEv(-0.5f))
        assertEquals("0", ManualMapping.formatEv(0f))
    }

    @Test
    fun manualStateFlags() {
        assertTrue(ManualState().isDefault)
        assertFalse(ManualState().isManualExposure)
        assertTrue(ManualState(iso = 400).isManualExposure)
        assertTrue(ManualState(shutterNs = 10_000_000L).isManualExposure)
        assertFalse(ManualState().isManualWb)
        assertTrue(ManualState(tempK = 3200).isManualWb)
        assertTrue(ManualState(tint = 10).isManualWb)
    }
}
