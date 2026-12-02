package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for independent Front/Back preview aspect assignment (P9). */
class FrontBackAspectTest {

    @Test
    fun cyclesThroughAllThree() {
        assertEquals(FrontBackAspect.FRONT_WIDE, FrontBackAspect.BOTH_PORTRAIT.next())
        assertEquals(FrontBackAspect.BACK_WIDE, FrontBackAspect.FRONT_WIDE.next())
        assertEquals(FrontBackAspect.BOTH_PORTRAIT, FrontBackAspect.BACK_WIDE.next())
    }

    @Test
    fun defaultBothPortrait() {
        assertEquals(9f / 16f, FrontBackAspect.BOTH_PORTRAIT.backAspect(), 1e-4f)
        assertEquals(9f / 16f, FrontBackAspect.BOTH_PORTRAIT.frontAspect(), 1e-4f)
    }

    @Test
    fun frontWideAssignsIndependently() {
        val a = FrontBackAspect.FRONT_WIDE
        assertEquals(9f / 16f, a.backAspect(), 1e-4f)    // back stays tall
        assertEquals(16f / 9f, a.frontAspect(), 1e-4f)   // front becomes wide
    }

    @Test
    fun backWideAssignsIndependently() {
        val a = FrontBackAspect.BACK_WIDE
        assertEquals(16f / 9f, a.backAspect(), 1e-4f)
        assertEquals(9f / 16f, a.frontAspect(), 1e-4f)
    }

    @Test
    fun oneCameraAspectDoesNotChangeTheOther() {
        // Across all modes the back and front aspects are independent (no shared value).
        for (a in FrontBackAspect.entries) {
            assertTrue(a.backAspect() > 0f && a.frontAspect() > 0f)
        }
        assertEquals(FrontBackAspect.BOTH_PORTRAIT.backAspect(), FrontBackAspect.FRONT_WIDE.backAspect(), 1e-4f)
        assertEquals(FrontBackAspect.BOTH_PORTRAIT.frontAspect(), FrontBackAspect.BACK_WIDE.frontAspect(), 1e-4f)
    }
}
