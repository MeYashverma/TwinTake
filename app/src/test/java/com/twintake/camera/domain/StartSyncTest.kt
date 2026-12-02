package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for the P3 startup origin anchor (first valid video frame defines PTS 0). */
class StartSyncTest {

    @Test
    fun noOriginDropsEverything() {
        val a = PtsAnchor()
        assertFalse(a.hasOrigin)
        assertNull(a.map(0))
        assertNull(a.map(500_000))
    }

    @Test
    fun zeroOriginIsIdentity() {
        val a = PtsAnchor()
        a.onVideo(0)
        assertEquals(0L, a.map(0))
        assertEquals(33_000L, a.map(33_000))
        assertEquals(1_000_000L, a.map(1_000_000))
    }

    @Test
    fun laggingFirstFrameReanchorsToZero() {
        val a = PtsAnchor()
        // Encoder warmup: first encoded video frame is at 1.5s, not 0.
        a.onVideo(1_500_000)
        assertEquals(0L, a.map(1_500_000))          // first frame -> 0
        assertEquals(33_000L, a.map(1_533_000))     // intervals preserved (no stretching)
        assertEquals(500_000L, a.map(2_000_000))
    }

    @Test
    fun audioLeadInBeforeFirstVideoIsDropped() {
        val a = PtsAnchor()
        a.onVideo(1_500_000)
        assertNull(a.map(0))                 // audio at the GL origin, before first picture
        assertNull(a.map(1_400_000))         // still before first video frame
        assertEquals(0L, a.map(1_500_000))   // aligned with first video frame
        assertEquals(100_000L, a.map(1_600_000))
    }

    @Test
    fun originIsIdempotent() {
        val a = PtsAnchor()
        a.onVideo(2_000_000)
        a.onVideo(5_000_000)   // later video frames must not move the origin
        assertEquals(2_000_000L, a.originUs)
        assertEquals(0L, a.map(2_000_000))
    }

    @Test
    fun avRelativeSyncPreserved() {
        val a = PtsAnchor()
        a.onVideo(1_500_000)
        val video = a.map(1_600_000)!!
        val audio = a.map(1_620_000)!!
        // A 20ms audio lead over that video frame stays 20ms after the common shift.
        assertEquals(20_000L, audio - video)
        assertTrue(video >= 0 && audio >= 0)
    }
}
