package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTrackerRectTest {

    @Test
    fun rectShrinksWithZoom() {
        val a = ZoomModel.trackerRect(15f, 0.5f, 0.5f, 9f / 16f)
        val b = ZoomModel.trackerRect(50f, 0.5f, 0.5f, 9f / 16f)
        assertTrue(b.w < a.w)
        assertTrue(b.h < a.h)
    }

    @Test
    fun rectMatchesPrimaryAspect() {
        val r = ZoomModel.trackerRect(20f, 0.5f, 0.5f, 9f / 16f)
        // height/width = 1/aspect = 16/9 (tall 9:16 window), not a square.
        assertEquals(16f / 9f, r.h / r.w, 1e-3f)
    }

    @Test
    fun rectCenterMovesWithWarp() {
        val centered = ZoomModel.trackerRect(30f, 0.5f, 0.5f, 9f / 16f)
        val shifted = ZoomModel.trackerRect(30f, 0.7f, 0.4f, 9f / 16f)
        assertTrue(shifted.cx > centered.cx) // pan/EIS offset moves the box right
        assertTrue(shifted.cy < centered.cy) // and up
        assertEquals(centered.w, shifted.w, 1e-4f) // size unchanged by position
    }

    @Test
    fun rectClampedInsideWideFrame() {
        val r = ZoomModel.trackerRect(15f, 0.99f, 0.99f, 9f / 16f)
        assertTrue(r.cx + r.w / 2 <= 1f + 1e-4f)
        assertTrue(r.cy + r.h / 2 <= 1f + 1e-4f)
        val l = ZoomModel.trackerRect(15f, 0f, 0f, 9f / 16f)
        assertTrue(l.cx - l.w / 2 >= -1e-4f)
        assertTrue(l.cy - l.h / 2 >= -1e-4f)
    }
}
