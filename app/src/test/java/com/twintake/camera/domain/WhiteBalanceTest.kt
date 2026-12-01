package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteBalanceTest {

    @Test
    fun neutralIsUnity() {
        val g = WhiteBalance.gains(6500, 0)
        assertEquals(1f, g.r, 1e-4f)
        assertEquals(1f, g.g1, 1e-4f)
        assertEquals(1f, g.b, 1e-4f)
    }

    @Test
    fun gainsNeverBelowOne() {
        for (t in intArrayOf(2000, 3000, 5000, 6500, 8000, 10000)) {
            for (tint in intArrayOf(-100, -50, 0, 50, 100)) {
                val g = WhiteBalance.gains(t, tint)
                assertTrue("r<1 at $t/$tint", g.r >= 1f - 1e-4f)
                assertTrue("g<1 at $t/$tint", g.g1 >= 1f - 1e-4f)
                assertTrue("b<1 at $t/$tint", g.b >= 1f - 1e-4f)
            }
        }
    }

    @Test
    fun warmerRaisesRedOverBlue() {
        val warm = WhiteBalance.gains(9000, 0)
        val cool = WhiteBalance.gains(3000, 0)
        assertTrue(warm.r / warm.b > cool.r / cool.b)
    }

    @Test
    fun positiveTintCutsGreen() {
        val magenta = WhiteBalance.gains(6500, 80)
        val green = WhiteBalance.gains(6500, -80)
        assertTrue(magenta.g1 / magenta.r < green.g1 / green.r)
    }

    @Test
    fun outOfRangeInputsAreClamped() {
        val a = WhiteBalance.gains(100, 500)
        val b = WhiteBalance.gains(2000, 100)
        assertEquals(a.r, b.r, 1e-4f)
        assertEquals(a.b, b.b, 1e-4f)
    }

    @Test
    fun arrayIsRggb() {
        val g = WhiteBalance.gains(8000, 20)
        val arr = g.toArray()
        assertEquals(4, arr.size)
        assertEquals(arr[1], arr[2], 0f) // both green sites equal
    }
}
