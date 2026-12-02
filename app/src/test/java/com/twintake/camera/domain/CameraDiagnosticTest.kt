package com.twintake.camera.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraDiagnosticTest {

    private fun cam(
        id: String = "0",
        raw: Boolean = false,
        heicNative: Boolean = false,
        heicSw: Boolean = false,
        jpegR: Boolean = false,
    ) = CameraDiagnostic(
        id = id, facing = "Back", logicalMultiCamera = false, physicalIds = emptyList(),
        hardwareLevel = "FULL", sensorOrientation = 90,
        activeArray = PhotoSize(8160, 6144), pixelArray = PhotoSize(8192, 6144),
        jpegSizes = listOf(PhotoSize(8160, 6144), PhotoSize(4080, 3072)),
        rawSupported = raw, rawSizes = if (raw) listOf(PhotoSize(8160, 6144)) else emptyList(),
        heicSizes = if (heicNative) listOf(PhotoSize(4080, 3072)) else emptyList(),
        jpegRSizes = if (jpegR) listOf(PhotoSize(4080, 3072)) else emptyList(),
        heicSoftwareEncodable = heicSw,
        dynamicRangeProfiles = listOf("SDR", "HLG10"),
        manualSensor = true, manualPostProcessing = true,
        exposureRangeNs = 1_000L..1_000_000_000L, isoRange = 50..6400,
        afModes = listOf("AUTO", "CONTINUOUS_PICTURE"), minFocusDistanceDiopters = 10f,
        flash = true, zoomRatioMin = 1f, zoomRatioMax = 10f, maxDigitalZoom = 10f,
    )

    @Test
    fun formatSummaryIsIndependentPerFormat() {
        val c = cam(raw = true, heicSw = true, jpegR = false)
        val s = c.formatSummary()
        assertTrue(s.contains("RAW✓"))
        assertTrue(s.contains("HEIC✓(software)"))
        assertTrue(s.contains("UltraHDR✗"))
    }

    @Test
    fun nativeHeicLabelledNative() {
        assertTrue(cam(heicNative = true).formatSummary().contains("HEIC✓(native)"))
    }

    @Test
    fun reportTextContainsRealFields() {
        val report = CameraDiagnosticReport(
            deviceModel = "CPH2731", androidSdk = 36, hevcEncoderPresent = true,
            concurrentPairs = listOf("0,1"), cameras = listOf(cam(raw = true, heicSw = true)),
        )
        val text = report.toText()
        assertTrue(text.contains("CPH2731"))
        assertTrue(text.contains("Camera 0"))
        assertTrue(text.contains("Hardware level: FULL"))
        assertTrue(text.contains("8160×6144"))
        assertTrue(text.contains("RAW supported: true"))
        assertTrue(text.contains("software HEIF: true"))
        assertTrue(text.contains("ISO range: 50..6400"))
        assertTrue(text.contains("HLG10"))
    }

    @Test
    fun unavailableFormatsReportedHonestly() {
        val c = cam(raw = false, heicNative = false, heicSw = false, jpegR = false)
        assertFalse(c.heicAvailable)
        assertFalse(c.ultraHdrSupported)
        val s = c.formatSummary()
        assertTrue(s.contains("RAW✗") && s.contains("HEIC✗") && s.contains("UltraHDR✗"))
    }
}
