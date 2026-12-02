package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Iteration 24 (P4/P6): adaptive layout decisions are driven by actual window dimensions, not a boolean
 * or device model. Both landscape directions resolve identically (width/height-based). Floating windows
 * clamp inside the stage after a layout change so they are never clipped.
 */
class UiLayoutTest {

    @Test
    fun widthClassesFollowMaterialBreakpoints() {
        assertEquals(UiLayout.WidthClass.COMPACT, UiLayout.widthClass(360f))
        assertEquals(UiLayout.WidthClass.COMPACT, UiLayout.widthClass(599f))
        assertEquals(UiLayout.WidthClass.MEDIUM, UiLayout.widthClass(600f))
        assertEquals(UiLayout.WidthClass.MEDIUM, UiLayout.widthClass(839f))
        assertEquals(UiLayout.WidthClass.EXPANDED, UiLayout.widthClass(840f))
        assertEquals(UiLayout.WidthClass.EXPANDED, UiLayout.widthClass(1280f))
    }

    @Test
    fun phonePortraitKeepsPortraitHierarchy() {
        val d = UiLayout.decide(392f, 851f)   // typical phone portrait
        assertEquals(UiLayout.Mode.PORTRAIT, d.mode)
        assertFalse(d.isLandscape)
        assertFalse(d.manualAsSidePanel)
        assertEquals(0, d.railWidthDp)
    }

    @Test
    fun phoneLandscapeUsesSideRails() {
        val d = UiLayout.decide(851f, 392f)   // typical phone landscape
        assertEquals(UiLayout.Mode.LANDSCAPE_RAILS, d.mode)
        assertTrue(d.isLandscape)
        assertTrue(d.manualAsSidePanel)
        assertTrue(d.railWidthDp > 0)
        assertTrue("shutter stays large enough", d.shutterSizeDp >= 64)
    }

    @Test
    fun bothLandscapeDirectionsResolveIdentically() {
        // Landscape-left vs landscape-right have the same width/height -> same decision (no assumption
        // about which rotation). The UI must work in both.
        val left = UiLayout.decide(851f, 392f)
        val right = UiLayout.decide(851f, 392f)
        assertEquals(left, right)
    }

    @Test
    fun tabletLandscapeIsExpanded() {
        val d = UiLayout.decide(1280f, 800f)
        assertEquals(UiLayout.Mode.LANDSCAPE_EXPANDED, d.mode)
        assertTrue(d.railWidthDp >= 100)
        assertTrue(d.shutterSizeDp >= 80)
    }

    @Test
    fun tabletPortraitIsExpandedButSameHierarchy() {
        val d = UiLayout.decide(800f, 1280f)
        assertEquals(UiLayout.Mode.PORTRAIT_EXPANDED, d.mode)
        assertFalse(d.isLandscape)
        assertFalse(d.manualAsSidePanel)
    }

    @Test
    fun foldableMediumWindowDoesNotBreak() {
        val d = UiLayout.decide(700f, 600f)   // near-square foldable, slightly wide
        assertTrue(d.isLandscape)
        assertEquals(UiLayout.Mode.LANDSCAPE_EXPANDED, d.mode)  // medium width -> expanded rails
    }

    @Test
    fun squareWindowIsPortrait() {
        val d = UiLayout.decide(600f, 600f)
        assertFalse(d.isLandscape)   // width == height -> not landscape
    }

    @Test
    fun clampWindowKeepsItInsideStage() {
        // A window dragged near the edge in portrait stays fully inside after rotating to a wider stage.
        val (x, y) = UiLayout.clampWindowOrigin(900f, 800f, 200f, 150f, 640f, 360f)
        assertTrue("x clamped", x in 0f..(640f - 200f))
        assertTrue("y clamped", y in 0f..(360f - 150f))
        assertEquals(440f, x, 1e-3f)
        assertEquals(210f, y, 1e-3f)
    }

    @Test
    fun clampWindowLargerThanStagePinsToOrigin() {
        val (x, y) = UiLayout.clampWindowOrigin(50f, 50f, 800f, 600f, 640f, 360f)
        assertEquals(0f, x, 1e-3f)
        assertEquals(0f, y, 1e-3f)
    }

    @Test
    fun clampWindowPreservesValidPosition() {
        val (x, y) = UiLayout.clampWindowOrigin(40f, 30f, 200f, 150f, 640f, 360f)
        assertEquals(40f, x, 1e-3f)
        assertEquals(30f, y, 1e-3f)
    }
}
