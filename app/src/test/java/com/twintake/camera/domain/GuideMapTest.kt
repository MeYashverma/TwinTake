package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the guide-map rectangle and tap-to-focus mapping are derived from the REAL sampler chain:
 * they shrink with zoom, move with the actual EIS warp, stay inside the overview, keep the window's
 * true aspect (no distortion), and map taps through the same rotation/zoom the shader applies.
 */
class GuideMapTest {

    private val sw = 4032
    private val sh = 3024
    private val winAspect = 9f / 16f
    private val overviewAspect = sh.toFloat() / sw.toFloat()   // 3:4 inset

    private fun crop(
        glScale: Float = 1f / 15f, guard: Float = 0.10f,
        dx: Float = 0f, dy: Float = 0f, roll: Float = 0f, mirror: Boolean = false,
        overscan: Float = 1.02f, shaderRot: Int = 90, aspectRot: Int = 90,
    ) = GuideMap.effectiveCrop(sw, sh, shaderRot, aspectRot, glScale, guard, dx, dy, roll, mirror, winAspect, overscan, overviewAspect)

    @Test
    fun centeredAtRest() {
        val r = crop()
        assertEquals(0.5f, r.cx, 1e-4f)
        assertEquals(0.5f, r.cy, 1e-4f)
    }

    @Test
    fun shrinksWithZoom() {
        val a = crop(glScale = 1f / 15f)
        val b = crop(glScale = 1f / 30f)
        assertEquals(a.w / 2f, b.w, 1e-4f)
        assertEquals(a.h / 2f, b.h, 1e-4f)
    }

    @Test
    fun movesWithRealWarpSizeUnchanged() {
        val rest = crop()
        val shifted = crop(dy = 0.05f)   // sensor-space warp -> upright shift via de-rotation
        assertTrue(shifted.cx > rest.cx)
        assertEquals(rest.w, shifted.w, 1e-4f)
        assertEquals(rest.h, shifted.h, 1e-4f)
    }

    @Test
    fun clampedInsideOverview() {
        val r = crop(dy = 0.45f)
        assertTrue(r.cx + r.w / 2f <= 1f + 1e-4f)
        val l = crop(dy = -0.45f)
        assertTrue(l.cx - l.w / 2f >= -1e-4f)
        assertTrue(r.cy + r.h / 2f <= 1f + 1e-4f)
        assertTrue(r.cy - r.h / 2f >= -1e-4f)
    }

    @Test
    fun mirrorFlipsHorizontalCenter() {
        val normal = crop(dy = 0.05f)
        val mirrored = crop(dy = 0.05f, mirror = true)
        assertEquals(1f - normal.cx, mirrored.cx, 1e-4f)
        assertEquals(normal.cy, mirrored.cy, 1e-4f)
    }

    @Test
    fun rollExpandsBoundingBox() {
        val plain = crop(roll = 0f)
        val rolled = crop(roll = 10f)
        assertTrue(rolled.w > plain.w)
        assertTrue(rolled.h > plain.h)
    }

    @Test
    fun renderedBoxKeepsWindowAspect() {
        val r = crop()
        // Drawn into the 3:4 overview, the box's on-screen aspect must equal the 9:16 primary window.
        val pixelAspect = (r.w / r.h) * overviewAspect
        assertEquals(winAspect, pixelAspect, 1e-3f)
    }

    @Test
    fun tapCenterMapsToSensorCenter() {
        val (x, y) = GuideMap.tapToSensor(0.5f, 0.5f, sw, sh, 0, 0, 1f, 0f, 0f, 0f, 0f, false, 4f / 3f, 1f)
        assertEquals(0.5f, x, 1e-4f)
        assertEquals(0.5f, y, 1e-4f)
    }

    @Test
    fun tapRotation90MatchesInverse() {
        // rot 90, no zoom/guard/overscan, window aspect == upright aspect -> pure rotation.
        val (x, y) = GuideMap.tapToSensor(0.2f, 0.3f, sw, sh, 90, 90, 1f, 0f, 0f, 0f, 0f, false, 0.75f, 1f)
        assertEquals(0.3f, x, 1e-3f)   // sx = ny
        assertEquals(0.8f, y, 1e-3f)   // sy = 1 - nx
    }

    @Test
    fun tapZoomPullsEdgeTowardCenter() {
        val wide = GuideMap.tapToSensor(0.9f, 0.5f, sw, sh, 0, 0, 1f, 0f, 0f, 0f, 0f, false, 4f / 3f, 1f)
        val zoomed = GuideMap.tapToSensor(0.9f, 0.5f, sw, sh, 0, 0, 0.5f, 0f, 0f, 0f, 0f, false, 4f / 3f, 1f)
        assertEquals(0.9f, wide.first, 1e-3f)
        assertEquals(0.7f, zoomed.first, 1e-3f)   // 2x zoom: edge tap lands nearer the center
        assertTrue(kotlin.math.abs(zoomed.first - 0.5f) < kotlin.math.abs(wide.first - 0.5f))
    }

    @Test
    fun maxPanZeroAt1x() {
        // At 1x the crop fills the frame -> no room to pan (never exposes black edges).
        assertEquals(0f, GuideMap.maxPan(1f), 1e-4f)
        assertEquals(0f, GuideMap.maxPan(0.5f), 1e-4f)   // coerced to >=1
    }

    @Test
    fun maxPanGrowsWithZoom() {
        assertTrue(GuideMap.maxPan(20f) > GuideMap.maxPan(5f))
        assertTrue(GuideMap.maxPan(100f) > GuideMap.maxPan(20f))
        // Bounded well below 0.5 so the guarded feed edge is never reached.
        assertTrue(GuideMap.maxPan(100f) < 0.5f)
    }

    @Test
    fun clampPanBoundsSymmetric() {
        val z = 30f
        val m = GuideMap.maxPan(z)
        assertEquals(m, GuideMap.clampPan(0.9f, z), 1e-4f)
        assertEquals(-m, GuideMap.clampPan(-0.9f, z), 1e-4f)
        assertEquals(0.1f, GuideMap.clampPan(0.1f, z), 1e-4f)   // within room: unchanged
        assertEquals(0f, GuideMap.clampPan(0.4f, 1f), 1e-4f)    // no room at 1x
    }

    @Test
    fun pannedCropStaysInsideGuardedFeed() {
        // At max pan the crop center + half-extent must not exceed the guarded feed edge (0.9 for a
        // 0.10 guard), so panning never reveals black. Use the real effectiveCrop with the pan added
        // as an upright warp (shaderRot 0 so warp == upright offset).
        val z = 40f
        val pan = GuideMap.maxPan(z)
        // rot 0 -> upright aspect 4:3; window AND overview sized to it (cover-fit no-op, as the renderer
        // guarantees), so the pan maps 1:1 to the crop center shift.
        val r = GuideMap.effectiveCrop(
            sw, sh, 0, 0, 1f / z, 0.10f, pan, 0f, 0f, false,
            4f / 3f, 1f, 4f / 3f,
        )
        assertTrue(r.cx + r.w / 2f <= 0.9f + 1e-3f)
        assertTrue(r.cx - r.w / 2f >= 0.1f - 1e-3f)
    }

    @Test
    fun windowFractionsCoverAndOverscan() {
        val (fx, fy) = GuideMap.windowFractions(0.75f, 0.5625f, 1f)
        assertEquals(0.75f, fx, 1e-3f)
        assertEquals(1f, fy, 1e-3f)
        val (fx2, fy2) = GuideMap.windowFractions(0.75f, 0.5625f, 2f)
        assertEquals(0.375f, fx2, 1e-3f)
        assertEquals(0.5f, fy2, 1e-3f)
    }
}
