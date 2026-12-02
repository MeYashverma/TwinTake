package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoMetadataTest {

    @Test
    fun realValuesFormatHonestly() {
        val m = PhotoMetadata(
            widthPx = 2268, heightPx = 4032, fileSizeBytes = 3_500_000,
            cameraLabel = "Back camera", iso = 400, shutterNs = 1_000_000,
            aperture = 1.8f, focalLengthMm = 4.0f, evCompensation = 1.0f,
        )
        assertEquals("ISO 400", m.isoLabel)
        assertEquals("1/1000", m.shutterLabel)
        assertEquals("f/1.8", m.apertureLabel)
        assertEquals("4 mm", m.focalLabel)
        assertEquals("+1 EV", m.evLabel)
        assertEquals("2268×4032 · 9.1 MP", m.sizeLabel)
    }

    @Test
    fun unknownValuesRenderAsEmDashNeverInvented() {
        val m = PhotoMetadata(widthPx = 100, heightPx = 100, fileSizeBytes = 0)
        assertEquals(PhotoMetadata.UNKNOWN, m.isoLabel)
        assertEquals(PhotoMetadata.UNKNOWN, m.shutterLabel)
        assertEquals(PhotoMetadata.UNKNOWN, m.apertureLabel)
        assertEquals(PhotoMetadata.UNKNOWN, m.focalLabel)
        assertEquals(PhotoMetadata.UNKNOWN, m.evLabel)
    }

    @Test
    fun fileSizeFormatting() {
        assertEquals("500 B", PhotoMetadata.formatBytes(500))
        assertEquals("2 KB", PhotoMetadata.formatBytes(2048))
        assertEquals("1.5 KB", PhotoMetadata.formatBytes(1536))
        assertEquals("5 MB", PhotoMetadata.formatBytes(5L * 1024 * 1024))
    }

    @Test
    fun megapixelsDerivedFromDimensions() {
        val m = PhotoMetadata(widthPx = 4032, heightPx = 3024, fileSizeBytes = 1)
        assertEquals(12.192768, m.megapixels, 1e-4)
    }
}
