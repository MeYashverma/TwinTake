package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusMappingTest {

    @Test
    fun farProgressMapsToInfinity() {
        // progress 1 = far = 0 diopters (infinity), regardless of the lens minimum.
        assertEquals(0f, FocusMapping.diopters(1f, 10f), 1e-4f)
    }

    @Test
    fun nearProgressMapsToLensMinimum() {
        // progress 0 = near = the lens's minimum focus distance (max diopters).
        assertEquals(10f, FocusMapping.diopters(0f, 10f), 1e-4f)
        assertEquals(2.5f, FocusMapping.diopters(0f, 2.5f), 1e-4f)
    }

    @Test
    fun midProgressIsLinearInDiopters() {
        assertEquals(5f, FocusMapping.diopters(0.5f, 10f), 1e-4f)
    }

    @Test
    fun fixedFocusLensAlwaysInfinity() {
        // minFocusDistance 0 = fixed-focus: never drive the lens, always 0 diopters.
        assertEquals(0f, FocusMapping.diopters(0f, 0f), 1e-4f)
        assertEquals(0f, FocusMapping.diopters(0.5f, 0f), 1e-4f)
    }

    @Test
    fun progressClampedAndMonotonic() {
        val near = FocusMapping.diopters(0.1f, 8f)
        val far = FocusMapping.diopters(0.9f, 8f)
        assertTrue(near > far) // nearer focus = larger diopters
        assertEquals(FocusMapping.diopters(0f, 8f), FocusMapping.diopters(-1f, 8f), 1e-4f)
        assertEquals(FocusMapping.diopters(1f, 8f), FocusMapping.diopters(2f, 8f), 1e-4f)
    }

    @Test
    fun labelsAreReadable() {
        assertEquals("∞", FocusMapping.label(1f))
        assertEquals("Near", FocusMapping.label(0f))
        assertTrue(FocusMapping.label(0.5f).endsWith("%"))
    }
}
