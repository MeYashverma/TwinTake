package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimPlanTest {

    @Test
    fun normalizeClampsToDuration() {
        val r = TrimPlan.normalize(-5, 999_999_999, 10_000_000)
        assertEquals(0, r.startUs)
        assertEquals(10_000_000, r.endUs)
    }

    @Test
    fun normalizeEnforcesMinimum() {
        val r = TrimPlan.normalize(5_000_000, 5_100_000, 10_000_000)
        assertTrue(r.durationUs >= TrimPlan.MIN_TRIM_US)
    }

    @Test
    fun minimumAnchoredAtEnd() {
        val r = TrimPlan.normalize(9_900_000, 10_000_000, 10_000_000)
        assertEquals(10_000_000, r.endUs)
        assertTrue(r.durationUs >= TrimPlan.MIN_TRIM_US)
    }

    @Test
    fun sampleInclusion() {
        val r = TrimPlan.Range(1_000_000, 5_000_000)
        assertFalse(TrimPlan.includeSample(999_999, r))
        assertTrue(TrimPlan.includeSample(1_000_000, r))
        assertTrue(TrimPlan.includeSample(4_999_999, r))
        assertFalse(TrimPlan.includeSample(5_000_000, r))
    }

    @Test
    fun rebaseStartsAtZero() {
        val r = TrimPlan.Range(2_000_000, 8_000_000)
        assertEquals(0, TrimPlan.rebasePts(2_000_000, r))
        assertEquals(1_500_000, TrimPlan.rebasePts(3_500_000, r))
        assertEquals(0, TrimPlan.rebasePts(1_000_000, r)) // never negative
    }

    @Test
    fun fullClipFlag() {
        assertTrue(TrimPlan.Range(0, 5_000_000).isFullClip)
        assertFalse(TrimPlan.Range(1, 5_000_000).isFullClip)
    }
}
