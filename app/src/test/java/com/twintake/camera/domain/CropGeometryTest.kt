package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropGeometryTest {

    private val eps = 1e-4f

    @Test
    fun portraitKeepsFullSensorWidth() {
        val r = CropGeometry.portraitCrop(4032, 3024)
        assertEquals(0f, r.left, eps)
        assertEquals(1f, r.right, eps)
        // height = width * 9/16 in sensor pixels -> 2268 / 3024
        assertEquals(2268f / 3024f, r.height, eps)
    }

    @Test
    fun landscapeKeepsFullSensorHeight() {
        val r = CropGeometry.landscapeCrop(4032, 3024)
        assertEquals(0f, r.top, eps)
        assertEquals(1f, r.bottom, eps)
        // width = height * 9/16 -> 1701 / 4032
        assertEquals(1701f / 4032f, r.width, eps)
    }

    @Test
    fun cropsAreCenteredAndDistinct() {
        val p = CropGeometry.portraitCrop(4032, 3024)
        val l = CropGeometry.landscapeCrop(4032, 3024)
        assertEquals(0.5f, (p.left + p.right) / 2, eps)
        assertEquals(0.5f, (p.top + p.bottom) / 2, eps)
        assertEquals(0.5f, (l.left + l.right) / 2, eps)
        assertEquals(0.5f, (l.top + l.bottom) / 2, eps)
        assertTrue("neither crop equals the other", p.width != l.width || p.height != l.height)
    }

    @Test
    fun portraitCropHasSixteenNineSensorAspect() {
        val r = CropGeometry.portraitCrop(4032, 3024)
        // In sensor space the portrait crop is 16:9 (it becomes 9:16 after the 90 deg rotation).
        assertEquals(16f / 9f, (r.width * 4032f) / (r.height * 3024f), 1e-3f)
    }

    @Test
    fun landscapeHeldSwapsRoles() {
        val p0 = CropGeometry.portraitCrop(4032, 3024, 0)
        val p1 = CropGeometry.portraitCrop(4032, 3024, 1)
        val l1 = CropGeometry.landscapeCrop(4032, 3024, 1)
        assertEquals(p0.width, l1.width, eps)
        assertEquals(p0.height, l1.height, eps)
        assertEquals(1f, p1.height, eps) // full sensor height when held sideways
    }

    @Test
    fun outputRotationBackCamera() {
        assertEquals(90, CropGeometry.outputRotation(90, front = false, quarterTurns = 0))
        assertEquals(0, CropGeometry.outputRotation(90, front = false, quarterTurns = 1))
        assertEquals(270, CropGeometry.outputRotation(90, front = false, quarterTurns = 2))
        assertEquals(180, CropGeometry.outputRotation(90, front = false, quarterTurns = 3))
    }

    @Test
    fun outputRotationFrontCamera() {
        assertEquals(270, CropGeometry.outputRotation(270, front = true, quarterTurns = 0))
        assertEquals(0, CropGeometry.outputRotation(270, front = true, quarterTurns = 1))
    }

    @Test
    fun insetShrinksUniformly() {
        val r = CropGeometry.Rect(0f, 0f, 1f, 1f).inset(0.2f)
        assertEquals(0.1f, r.left, eps)
        assertEquals(0.9f, r.right, eps)
        assertEquals(0.8f, r.width, eps)
    }

    @Test
    fun scaledAboutCenterStaysCentered() {
        val r = CropGeometry.Rect(0.2f, 0.3f, 0.8f, 0.7f).scaledAboutCenter(0.5f)
        assertEquals(0.5f, (r.left + r.right) / 2, eps)
        assertEquals(0.5f, (r.top + r.bottom) / 2, eps)
        assertEquals(0.3f, r.width, eps)
    }

    @Test
    fun shiftedClampsInsideSensor() {
        val r = CropGeometry.Rect(0f, 0f, 0.5f, 0.5f).shifted(0.9f, -0.4f)
        assertEquals(0.5f, r.left, eps)
        assertEquals(0f, r.top, eps)
        assertEquals(1f, r.right, eps)
    }

    @Test
    fun outputSizes() {
        assertEquals(1080 to 1920, CropGeometry.portraitSize(false))
        assertEquals(2160 to 3840, CropGeometry.portraitSize(true))
        assertEquals(1920 to 1080, CropGeometry.landscapeSize(false))
        assertEquals(3840 to 2160, CropGeometry.landscapeSize(true))
    }

    @Test
    fun nonFourThreeSensorStillValid() {
        // 16:9 native stream: portrait crop height would exceed sensor height -> clamped.
        val p = CropGeometry.portraitCrop(3840, 2160)
        assertTrue(p.height <= 1f + eps)
        assertTrue(p.width <= 1f + eps)
        val l = CropGeometry.landscapeCrop(3840, 2160)
        assertEquals(1f, l.height, eps) // full sensor height stays the horizontal extent
        assertEquals(1215f / 3840f, l.width, eps)
    }

    @Test
    fun coverToAspectNoOpWhenMatching() {
        // A 9:16 surface for the portrait crop (and 16:9 for landscape) must be left untouched.
        val p = CropGeometry.portraitCrop(1920, 1440)
        val r = CropGeometry.coverToAspect(p, 1920, 1440, 90, 1080, 1920)
        assertEquals(p.width, r.width, eps)
        assertEquals(p.height, r.height, eps)
        val l = CropGeometry.landscapeCrop(1920, 1440)
        val r2 = CropGeometry.coverToAspect(l, 1920, 1440, 90, 1920, 1080)
        assertEquals(l.width, r2.width, eps)
        assertEquals(l.height, r2.height, eps)
    }

    @Test
    fun coverToAspectCenterCropsInsteadOfStretching() {
        // Force a square surface: the crop must center-crop so output aspect == 1 (circles stay round).
        val p = CropGeometry.portraitCrop(1920, 1440)
        val r = CropGeometry.coverToAspect(p, 1920, 1440, 90, 1000, 1000)
        val outW = r.height * 1440f   // 90 deg swaps the output axes
        val outH = r.width * 1920f
        assertEquals(1f, outW / outH, 1e-3f)
        assertEquals(0.5f, (r.left + r.right) / 2f, eps)   // centered
        assertTrue(r.width < p.width)                       // cropped, never stretched
        assertEquals(p.height, r.height, eps)
    }

    @Test
    fun coverToAspectPreservesCenterLandscape() {
        val l = CropGeometry.landscapeCrop(1920, 1440)
        val r = CropGeometry.coverToAspect(l, 1920, 1440, 90, 1000, 1000)
        assertEquals((l.left + l.right) / 2f, (r.left + r.right) / 2f, eps)
        assertEquals((l.top + l.bottom) / 2f, (r.top + r.bottom) / 2f, eps)
        val outW = r.height * 1440f
        val outH = r.width * 1920f
        assertEquals(1f, outW / outH, 1e-3f)
    }

    // ---- Exact center-crop UV scaling (batch 7) ----

    @Test
    fun coverUvScaleTallFrameIntoWideBoxCropsTopBottom() {
        // 9:16 sensor frame into a 16:9 viewport: keep full width, crop top/bottom.
        val (sx, sy) = CropGeometry.coverUvScale(9f / 16f, 16f / 9f)
        assertEquals(1f, sx, eps)
        assertEquals((9f / 16f) / (16f / 9f), sy, eps)   // inputAspect / outputAspect
        assertTrue(sy < 1f)
    }

    @Test
    fun coverUvScaleWideFrameIntoTallBoxCropsLeftRight() {
        // 16:9 frame into a 9:16 viewport: keep full height, crop left/right.
        val (sx, sy) = CropGeometry.coverUvScale(16f / 9f, 9f / 16f)
        assertEquals(1f, sy, eps)
        assertEquals((9f / 16f) / (16f / 9f), sx, eps)   // outputAspect / inputAspect
        assertTrue(sx < 1f)
    }

    @Test
    fun coverUvScaleMatchingAspectIsNoOp() {
        val (sx, sy) = CropGeometry.coverUvScale(16f / 9f, 16f / 9f)
        assertEquals(1f, sx, eps)
        assertEquals(1f, sy, eps)
    }

    @Test
    fun coverUvScaleUndistortionInvariant() {
        // After scaling, the sampled region's aspect must equal the viewport aspect (1:1 proportions).
        val cases = listOf(
            (9f / 16f) to (16f / 9f), (16f / 9f) to (9f / 16f),
            1f to (16f / 9f), (4f / 3f) to (9f / 16f), (16f / 9f) to 1f,
        )
        for ((input, output) in cases) {
            val (sx, sy) = CropGeometry.coverUvScale(input, output)
            assertEquals(output, input * sx / sy, 1e-3f)
        }
    }

    @Test
    fun screenAspectSwapsAxesOnQuarterTurn() {
        val p = CropGeometry.portraitCrop(1920, 1440)   // full width, height = width*9/16
        // Upright (90 deg): the portrait file is 9:16 on screen.
        assertEquals(9f / 16f, CropGeometry.screenAspect(p, 1920, 1440, 90), 1e-3f)
        // No rotation: sensor-space aspect (wide).
        assertEquals(16f / 9f, CropGeometry.screenAspect(p, 1920, 1440, 0), 1e-3f)
        val l = CropGeometry.landscapeCrop(1920, 1440)
        assertEquals(16f / 9f, CropGeometry.screenAspect(l, 1920, 1440, 90), 1e-3f)
        assertEquals(16f / 9f, CropGeometry.screenAspect(l, 1920, 1440, 270), 1e-3f)
    }

    @Test
    fun fullUprightFrameCropsBothFormatsWithoutSqueeze() {
        // Batch 11: one full upright frame feeds both views via viewport-clip. A 4:3 sensor upright is 3:4
        // (0.75): wider than 9:16 -> the 9:16 view crops LEFT/RIGHT (never squeezes sideways); taller than
        // 16:9 -> the 16:9 view crops TOP/BOTTOM (wide horizontal view). Both keep true squares.
        val full = CropGeometry.Rect(0f, 0f, 1f, 1f)
        val upright = CropGeometry.screenAspect(full, 1920, 1440, 90)   // 0.75
        assertTrue(upright > 9f / 16f)
        assertTrue(upright < 16f / 9f)
    }

    @Test
    fun fullUprightFrameIsWiderThanPortraitCrop() {
        // Batch 10: the 16:9 landscape uses the FULL sensor horizontal FOV (more left/right), wider than
        // the 9:16 crop's narrow width — ContentCam parity. Screen width after upright 90 deg = height*sensorH.
        val sensorW = 1920
        val sensorH = 1440
        val full = CropGeometry.Rect(0f, 0f, 1f, 1f)
        val portrait = CropGeometry.portraitCrop(sensorW, sensorH)
        val fullWidth = full.height * sensorH          // 1440 (full sensor height on screen)
        val portraitWidth = portrait.height * sensorH  // 1080 (9:16 crop width on screen)
        assertTrue(fullWidth > portraitWidth)
    }

    @Test
    fun fullUprightFrameCroppedToLandscapeIsUndistorted() {
        // Bulletproof 16:9 path (batch 8): the FULL sensor frame drawn upright (3:4) and center-cropped
        // to 16:9 in screen space. Same rotation as the 9:16 main, so it can't squash on any HAL.
        val full = CropGeometry.Rect(0f, 0f, 1f, 1f)
        val input = CropGeometry.screenAspect(full, 1920, 1440, 90)   // 1440/1920 = 0.75 upright
        assertEquals(0.75f, input, 1e-3f)
        val (sx, sy) = CropGeometry.coverUvScale(input, 16f / 9f)
        assertEquals(1f, sx, eps)                                     // keep full width (wide FOV)
        assertTrue(sy < 1f)                                         // crop top/bottom only
        assertEquals(16f / 9f, input * sx / sy, 1e-3f)              // result fills 16:9 undistorted
    }

    @Test
    fun portraitCropInLandscapeBoxIsCenterCroppedNotSquashed() {
        // The reported bug: a portrait feed mapped 1:1 into a 16:9 box. The UV scale must crop it.
        val p = CropGeometry.portraitCrop(1920, 1440)
        val input = CropGeometry.screenAspect(p, 1920, 1440, 90)   // 9:16
        val (sx, sy) = CropGeometry.coverUvScale(input, 16f / 9f)
        assertEquals(1f, sx, eps)
        assertTrue(sy < 1f)                                       // top/bottom cropped
        assertEquals(16f / 9f, input * sx / sy, 1e-3f)            // result fills 16:9 undistorted
    }
}
