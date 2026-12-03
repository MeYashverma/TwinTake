package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonLockTest {

    private val img43 = 4f / 3f
    private val out169 = 16f / 9f
    private val out916 = 9f / 16f

    @Test fun noCropWhenLevel() {
        assertEquals(1f, HorizonLock.cropScale(img43, out169, 0f), 1e-4f)
        assertEquals(1f, HorizonLock.cropScale(img43, out916, 0f), 1e-4f)
        assertEquals(1f, HorizonLock.cropScale(1f, 1f, 180f), 1e-4f)
        assertEquals(1f, HorizonLock.cropScale(img43, out169, 360f), 1e-4f)
    }

    @Test fun cropNeverShrinks() {
        var deg = -360f
        while (deg <= 360f) {
            assertTrue("scale>=1 at $deg", HorizonLock.cropScale(img43, out169, deg) >= 1f - 1e-4f)
            assertTrue("scale>=1 portrait at $deg", HorizonLock.cropScale(img43, out916, deg) >= 1f - 1e-4f)
            deg += 7f
        }
    }

    @Test fun symmetricInSign() {
        for (deg in floatArrayOf(12f, 33f, 45f, 60f, 90f, 123f)) {
            assertEquals(HorizonLock.cropScale(img43, out169, deg), HorizonLock.cropScale(img43, out169, -deg), 1e-4f)
        }
    }

    @Test fun period180() {
        for (deg in floatArrayOf(10f, 45f, 80f)) {
            assertEquals(HorizonLock.cropScale(img43, out169, deg), HorizonLock.cropScale(img43, out169, deg + 180f), 1e-3f)
        }
    }

    @Test fun knownWideCropAt45() {
        // 16:9 window from a 4:3 sensor: worst-case ~1.473x near 45deg.
        assertEquals(1.4731f, HorizonLock.cropScale(img43, out169, 45f), 0.01f)
    }

    @Test fun knownTallCropAt45() {
        // 9:16 window from a 4:3 sensor has lots of horizontal headroom -> only ~1.105x at 45deg.
        assertEquals(1.1049f, HorizonLock.cropScale(img43, out916, 45f), 0.01f)
    }

    @Test fun squareInSquareAt45IsSqrt2() {
        assertEquals(1.41421f, HorizonLock.cropScale(1f, 1f, 45f), 1e-3f)
    }

    @Test fun coverageHoldsAtEveryAngle() {
        // The inscribed window must fit inside the rotated image for BOTH aspects across a full rotation.
        var deg = 0f
        while (deg < 360f) {
            assertTrue("16:9 covers at $deg", HorizonLock.covers(img43, out169, deg))
            assertTrue("9:16 covers at $deg", HorizonLock.covers(img43, out916, deg))
            assertTrue("square covers at $deg", HorizonLock.covers(1f, 1f, deg))
            deg += 3f
        }
    }

    @Test fun maxCropIsWorstCase() {
        val max = HorizonLock.maxCropScale(img43, out169)
        // Worst case is at an intermediate angle (~60deg for 16:9 from 4:3), not 45deg.
        assertEquals(1.53f, max, 0.01f)
        var deg = 0f
        while (deg < 360f) {
            assertTrue(HorizonLock.cropScale(img43, out169, deg) <= max + 1e-3f)
            deg += 5f
        }
    }

    @Test fun supportedWithinBudget() {
        assertTrue(HorizonLock.isSupported(img43, out169, 2.0f))
        assertTrue(HorizonLock.isSupported(img43, out916, 2.0f))
        // A square window from a very wide sensor peaks above 2x -> honestly gated.
        assertTrue(!HorizonLock.isSupported(3f, 1f, 1.2f))
    }

    @Test fun linearFractionIsReciprocal() {
        val s = HorizonLock.cropScale(img43, out169, 30f)
        assertEquals(1f / s, HorizonLock.linearFraction(img43, out169, 30f), 1e-4f)
    }

    @Test fun upsideDownIsLevelCrop() {
        // At 180deg the image is upside-down but axis-aligned again -> same fit as 0deg (no extra crop).
        assertEquals(HorizonLock.cropScale(img43, out169, 0f), HorizonLock.cropScale(img43, out169, 180f), 1e-4f)
    }
}
