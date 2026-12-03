package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizationModeTest {

    @Test fun offDisablesEverything() {
        val m = StabilizationMode.OFF
        assertFalse(m.active)
        assertFalse(m.stabilization)
        assertFalse(m.leveling)
        assertFalse(m.fullHorizon)
    }

    @Test fun standardLevelsWithoutFullHorizon() {
        val m = StabilizationMode.STANDARD
        assertTrue(m.active)
        assertTrue(m.stabilization)
        assertTrue(m.leveling)
        assertFalse(m.fullHorizon)
    }

    @Test fun horizonLockIsFullRange() {
        val m = StabilizationMode.HORIZON_LOCK
        assertTrue(m.active)
        assertTrue(m.leveling)
        assertTrue(m.fullHorizon)
    }

    @Test fun legacyMigrationKeepsFamiliarFraming() {
        // Old horizonLock=true was small-angle leveling -> STANDARD, not the new full-range mode.
        assertEquals(StabilizationMode.STANDARD, StabilizationMode.fromLegacy(true, true))
        assertEquals(StabilizationMode.STANDARD, StabilizationMode.fromLegacy(true, false))
        assertEquals(StabilizationMode.OFF, StabilizationMode.fromLegacy(false, true))
        assertEquals(StabilizationMode.OFF, StabilizationMode.fromLegacy(false, false))
    }

    @Test fun nameRoundTrip() {
        for (m in StabilizationMode.entries) {
            assertEquals(m, StabilizationMode.fromName(m.name))
        }
        assertEquals(StabilizationMode.STANDARD, StabilizationMode.fromName(null))
        assertEquals(StabilizationMode.STANDARD, StabilizationMode.fromName("nonsense"))
    }

    @Test fun labels() {
        assertEquals("Off", StabilizationMode.OFF.label)
        assertEquals("Standard", StabilizationMode.STANDARD.label)
        assertEquals("Horizon Lock", StabilizationMode.HORIZON_LOCK.label)
    }
}
