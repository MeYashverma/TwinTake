package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoFormatSelectionTest {

    private val sizes = listOf(
        PhotoSize(4032, 3024),   // 12.19 MP
        PhotoSize(4000, 3000),   // 12.0 MP
        PhotoSize(3840, 2160),   // 8.29 MP
        PhotoSize(3264, 2448),   // 7.99 MP
        PhotoSize(1920, 1080),   // 2.07 MP
    )
    private val caps = PhotoCapabilities(jpegSizes = sizes)

    @Test
    fun jpegAlwaysResolvesEvenWithNoProbedSizes() {
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.JPEG, false, PhotoCapabilities())
        assertEquals(PhotoFormat.JPEG, r.format)
        assertTrue(r.captureSize.pixels > 0)
    }

    @Test
    fun maxPicksLargestRealSize() {
        assertEquals(PhotoSize(4032, 3024), PhotoFormatSelection.pickSize(PhotoResolution.MAX, sizes))
    }

    @Test
    fun tiersPickLargestWithinBudget() {
        assertEquals(PhotoSize(4000, 3000), PhotoFormatSelection.pickSize(PhotoResolution.MP12, sizes))
        assertEquals(PhotoSize(3264, 2448), PhotoFormatSelection.pickSize(PhotoResolution.MP8, sizes))
        assertEquals(PhotoSize(3840, 2160), PhotoFormatSelection.pickSize(PhotoResolution.UHD4K, sizes))
    }

    @Test
    fun tierNeverUpscalesBeyondMax() {
        // Only a small size available: every tier resolves to that real size, never a fake bigger one.
        val small = listOf(PhotoSize(1920, 1080))
        assertEquals(PhotoSize(1920, 1080), PhotoFormatSelection.pickSize(PhotoResolution.MP12, small))
        assertEquals(PhotoSize(1920, 1080), PhotoFormatSelection.pickSize(PhotoResolution.MAX, small))
    }

    @Test
    fun heicUnsupportedFallsBackToJpegWithReason() {
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.HEIC, false, caps)
        assertEquals(PhotoFormat.JPEG, r.format)
        assertTrue(r.notes.any { it.contains("HEIC") })
    }

    @Test
    fun ultraHdrNotImplementedFallsBackToJpegWithReason() {
        // Even on a capable device, Ultra HDR is gated off until the gain-map crop ships (Phase C).
        val c = caps.copy(jpegRSizes = sizes)
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.ULTRA_HDR, false, c, ultraHdrImplemented = false)
        assertEquals(PhotoFormat.JPEG, r.format)
        assertTrue(r.notes.any { it.contains("Ultra HDR") })
    }

    @Test
    fun ultraHdrUnsupportedDeviceFallsBackEvenWhenImplemented() {
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.ULTRA_HDR, false, caps, ultraHdrImplemented = true)
        assertEquals(PhotoFormat.JPEG, r.format)
        assertTrue(r.notes.any { it.contains("Ultra HDR") })
    }

    @Test
    fun supportedFormatsAreKept() {
        val c = caps.copy(heicSizes = sizes, jpegRSizes = sizes, hasRaw = true)
        assertEquals(PhotoFormat.HEIC, PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.HEIC, false, c).format)
        assertEquals(PhotoFormat.ULTRA_HDR, PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.ULTRA_HDR, false, c, ultraHdrImplemented = true).format)
        assertTrue(PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.JPEG, true, c, rawImplemented = true).rawEnabled)
    }

    @Test
    fun rawUnsupportedDisabledWithReason() {
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.JPEG, true, caps)
        assertFalse(r.rawEnabled)
        assertTrue(r.notes.any { it.contains("RAW") })
    }

    @Test
    fun disabledOptionsExplainEveryUnsupportedFeature() {
        val d = PhotoFormatSelection.disabledOptions(caps)
        assertTrue(d.containsKey("heic"))
        assertTrue(d.containsKey("ultrahdr"))
        assertTrue(d.containsKey("raw"))
        assertTrue(d.containsKey("flash"))
        val full = caps.copy(heicSizes = sizes, jpegRSizes = sizes, hasRaw = true, hasFlash = true)
        assertTrue(PhotoFormatSelection.disabledOptions(full, ultraHdrImplemented = true, rawImplemented = true).isEmpty())
    }

    @Test
    fun resolutionChoicesShowRealSizes() {
        val choices = PhotoFormatSelection.resolutionChoices(caps)
        assertEquals(4, choices.size)
        assertTrue(choices.all { it.second.pixels > 0 })
        assertEquals(PhotoSize(4032, 3024), choices.first { it.first == PhotoResolution.MAX }.second)
    }

    @Test
    fun photoSizeMegapixelsIsHonest() {
        assertEquals(12.192768, PhotoSize(4032, 3024).megapixels, 1e-4)
        assertEquals(4032f / 3024f, PhotoSize(4032, 3024).aspect, 1e-4f)
    }

    // ---- Iteration 23: independent gates + software HEIF ----

    @Test
    fun softwareHeifIsAvailableWithoutNativeHeic() {
        val c = caps.copy(heicSoftwareEncodable = true)   // no native heicSizes
        assertTrue(c.heicAvailable)
        assertTrue(c.heicIsSoftware)
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.HEIC, false, c)
        assertEquals(PhotoFormat.HEIC, r.format)
        assertTrue(r.heicSoftware)
        assertTrue(r.notes.any { it.contains("software", ignoreCase = true) })
    }

    @Test
    fun nativeHeicIsNotSoftware() {
        val c = caps.copy(heicSizes = sizes, heicSoftwareEncodable = true)
        assertTrue(c.supportsHeic)
        assertFalse(c.heicIsSoftware)
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.HEIC, false, c)
        assertEquals(PhotoFormat.HEIC, r.format)
        assertFalse(r.heicSoftware)
    }

    @Test
    fun formatsAreIndependent_rawFailureDoesNotDisableHeicOrHdr() {
        // RAW unsupported, but software HEIF + native JPEG_R present: HEIC and Ultra HDR stay enabled.
        val c = caps.copy(hasRaw = false, heicSoftwareEncodable = true, jpegRSizes = sizes)
        val d = PhotoFormatSelection.disabledOptions(c)
        assertTrue(d.containsKey("raw"))
        assertFalse(d.containsKey("heic"))
        assertFalse(d.containsKey("ultrahdr"))
    }

    @Test
    fun formatsAreIndependent_heicFailureDoesNotDisableHdr() {
        val c = caps.copy(heicSoftwareEncodable = false, jpegRSizes = sizes)   // no HEIC, but JPEG_R
        val d = PhotoFormatSelection.disabledOptions(c)
        assertTrue(d.containsKey("heic"))
        assertFalse(d.containsKey("ultrahdr"))
    }

    @Test
    fun formatOptionsReportAccurateStatus() {
        val c = caps.copy(heicSoftwareEncodable = true, jpegRSizes = sizes, hasRaw = true)
        val opts = PhotoFormatSelection.formatOptions(c)
        assertEquals(3, opts.size)
        assertTrue(opts.first { it.format == PhotoFormat.JPEG }.enabled)
        val heic = opts.first { it.format == PhotoFormat.HEIC }
        assertTrue(heic.enabled)
        assertEquals("HEIF (software)", heic.label)
        assertTrue(opts.first { it.format == PhotoFormat.ULTRA_HDR }.enabled)
    }

    @Test
    fun rawResolvesWhenSupportedAndImplemented() {
        val c = caps.copy(hasRaw = true, rawSizes = listOf(PhotoSize(8160, 6144)))
        val r = PhotoFormatSelection.resolve(PhotoResolution.MAX, PhotoFormat.JPEG, true, c)
        assertTrue(r.rawEnabled)
        assertEquals(PhotoSize(8160, 6144), c.maxRaw)
    }
}
