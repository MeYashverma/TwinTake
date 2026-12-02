package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCropGeometryTest {

    private val eps = 1e-3f

    @Test
    fun fullRectMapsToWholeBitmap() {
        val r = PhotoCropGeometry.pixelRect(CropGeometry.Rect(0f, 0f, 1f, 1f), 4032, 3024)
        assertEquals(0, r.left); assertEquals(0, r.top)
        assertEquals(4032, r.right); assertEquals(3024, r.bottom)
    }

    @Test
    fun uprightPortraitKeepsFullHeightCropsSides() {
        // Upright frame 3024x4032 (device held upright on a 4:3 sensor).
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 1f)
        val crop = PhotoCropGeometry.aspectCrop(region, portrait = true)
        assertEquals(4032, crop.height)          // full upright height
        assertEquals(2268, crop.width)           // 4032*9/16
        assertEquals(9f / 16f, crop.width.toFloat() / crop.height, eps)
        assertEquals(1512, (crop.left + crop.right) / 2)   // centered
    }

    @Test
    fun uprightLandscapeKeepsFullWidthCropsTopBottom() {
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 1f)
        val crop = PhotoCropGeometry.aspectCrop(region, portrait = false)
        assertEquals(3024, crop.width)           // full upright width
        assertEquals(1701, crop.height)          // 3024*9/16
        assertEquals(16f / 9f, crop.width.toFloat() / crop.height, eps)
    }

    @Test
    fun portraitAndLandscapeAreDistinctCenteredCrops() {
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 1f)
        val p = PhotoCropGeometry.aspectCrop(region, true)
        val l = PhotoCropGeometry.aspectCrop(region, false)
        assertTrue("crops differ", p.width != l.width || p.height != l.height)
        assertEquals(1512, (p.left + p.right) / 2)
        assertEquals(1512, (l.left + l.right) / 2)
    }

    @Test
    fun digitalZoomMatchesPreviewRegion() {
        // Hand-computed parity: 3024x4032 upright, 2x digital (glScale 0.5) -> 1134x2016 portrait.
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 0.5f)
        val crop = PhotoCropGeometry.aspectCrop(region, portrait = true)
        assertEquals(1134, crop.width)
        assertEquals(2016, crop.height)
        assertEquals(9f / 16f, crop.width.toFloat() / crop.height, eps)
    }

    @Test
    fun noZoomUsesWholeFrame() {
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 1f)
        assertEquals(0, region.left); assertEquals(0, region.top)
        assertEquals(3024, region.width); assertEquals(4032, region.height)
    }

    @Test
    fun zoomRegionStaysInsideFrameWithPan() {
        val region = PhotoCropGeometry.zoomedRegion(3024, 4032, 0.5f, panX = 0.4f, panY = -0.4f)
        assertTrue(region.left >= 0 && region.top >= 0)
        assertTrue(region.right <= 3024 && region.bottom <= 4032)
        assertEquals(1512, region.width); assertEquals(2016, region.height)
    }

    @Test
    fun rotatedSizeSwapsOnlyOnOddQuarterTurns() {
        assertEquals(100 to 200, PhotoCropGeometry.rotatedSize(100, 200, 0))
        assertEquals(200 to 100, PhotoCropGeometry.rotatedSize(100, 200, 90))
        assertEquals(100 to 200, PhotoCropGeometry.rotatedSize(100, 200, 180))
        assertEquals(200 to 100, PhotoCropGeometry.rotatedSize(100, 200, 270))
    }

    @Test
    fun uprightRotationFixesUnorientedSensorFrame() {
        // HAL left sensor-landscape 4032x3024 with no EXIF, device upright (desiredRot 90).
        assertEquals(90, PhotoCropGeometry.uprightRotation(4032, 3024, 4032, 3024, 90))
        // HAL already produced upright 3024x4032 -> no extra rotation.
        assertEquals(0, PhotoCropGeometry.uprightRotation(3024, 4032, 4032, 3024, 90))
    }

    @Test
    fun uprightRotationNoOpWhenDeviceLandscape() {
        // Device landscape: upright == sensor-landscape (desiredRot 0), already upright.
        assertEquals(0, PhotoCropGeometry.uprightRotation(4032, 3024, 4032, 3024, 0))
    }

    @Test
    fun outputDimsAreUprightForAllRotations() {
        for (turns in 0..3) {
            val rot = CropGeometry.outputRotation(90, false, turns, 0)
            val (pw, ph) = PhotoCropGeometry.outputDims(4032, 3024, true, rot)
            val (lw, lh) = PhotoCropGeometry.outputDims(4032, 3024, false, rot)
            assertEquals("portrait 9:16 turns=$turns", 9f / 16f, pw.toFloat() / ph, eps)
            assertEquals("landscape 16:9 turns=$turns", 16f / 9f, lw.toFloat() / lh, eps)
        }
    }

    @Test
    fun frontCameraOutputDimsAreUpright() {
        for (turns in 0..3) {
            val rot = CropGeometry.outputRotation(270, true, turns, 0)
            val (pw, ph) = PhotoCropGeometry.outputDims(4032, 3024, true, rot)
            assertEquals("front portrait 9:16 turns=$turns", 9f / 16f, pw.toFloat() / ph, eps)
        }
    }

    @Test
    fun pixelRectClampsAndNeverZero() {
        val r = PhotoCropGeometry.pixelRect(CropGeometry.Rect(-0.2f, -0.2f, 1.2f, 1.2f), 100, 100)
        assertTrue(r.left >= 0 && r.top >= 0 && r.right <= 100 && r.bottom <= 100)
        assertTrue(r.width >= 1 && r.height >= 1)
    }

    @Test
    fun tinyBitmapStillProducesOnePixel() {
        val region = PhotoCropGeometry.zoomedRegion(1, 1, 1f)
        val crop = PhotoCropGeometry.aspectCrop(region, true)
        assertTrue(crop.width >= 1 && crop.height >= 1)
    }

    @Test
    fun oddSensorSizeKeepsAspectWithinTolerance() {
        val (pw, ph) = PhotoCropGeometry.outputDims(3999, 2999, true, 90)
        assertEquals(9f / 16f, pw.toFloat() / ph, 0.01f)
        val (lw, lh) = PhotoCropGeometry.outputDims(3999, 2999, false, 90)
        assertEquals(16f / 9f, lw.toFloat() / lh, 0.01f)
    }

    @Test
    fun megapixelsAndLabelAreHonest() {
        assertEquals(12.192768, PhotoCropGeometry.megapixels(4032, 3024), 1e-4)
        assertEquals("4032×3024 · 12.2 MP", PhotoCropGeometry.sizeLabel(4032, 3024))
        assertEquals("8.3", PhotoCropGeometry.formatMp(3840.0 * 2160.0 / 1_000_000.0))
    }
}
