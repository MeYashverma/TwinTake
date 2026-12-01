package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class FileNamingTest {

    @Test
    fun sanitizesUnsafeCharacters() {
        assertEquals("My Project", FileNaming.sanitizeProject("My Project"))
        assertEquals("Vlog2026", FileNaming.sanitizeProject("Vlog/2026:*?"))
        assertEquals("Untitled", FileNaming.sanitizeProject("   "))
        assertEquals("Untitled", FileNaming.sanitizeProject("///"))
    }

    @Test
    fun keepsUnicodeLetters() {
        assertEquals("Café Mumbai", FileNaming.sanitizeProject("Café Mumbai"))
    }

    @Test
    fun takeFileNames() {
        assertEquals("TT_My_Project_001_P.mp4", FileNaming.takeFileName("My Project", 1, true, null))
        assertEquals("TT_My_Project_012_L.mp4", FileNaming.takeFileName("My Project", 12, false, null))
        assertEquals(
            "TT_Demo_003_P_20261201_143022.mp4",
            FileNaming.takeFileName("Demo", 3, true, "20261201_143022"),
        )
    }

    @Test
    fun timestampFormat() {
        // 2026-12-01 14:30:22 UTC
        val millis = 1796135422000L
        assertEquals("20261201_143022", FileNaming.timestamp(millis, TimeZone.getTimeZone("UTC")))
    }

    @Test
    fun trimmedName() {
        assertEquals("TT_Demo_001_P_trim.mp4", FileNaming.trimmedFileName("TT_Demo_001_P.mp4"))
    }

    @Test
    fun longProjectTruncated() {
        val name = FileNaming.sanitizeProject("a".repeat(100))
        assertTrue(name.length <= 40)
    }
}
