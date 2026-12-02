package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoFileNamingTest {

    @Test
    fun photoNamesReuseTakeBase() {
        assertEquals("TT_My_Project_001_P.jpg", FileNaming.photoFileName("My Project", 1, true, null, "jpg"))
        assertEquals("TT_My_Project_001_L.heic", FileNaming.photoFileName("My Project", 1, false, null, "heic"))
        assertEquals("TT_My_Project_042_P.jpg", FileNaming.photoFileName("My Project", 42, true, null, "jpg"))
    }

    @Test
    fun photoNameWithTimestamp() {
        assertEquals(
            "TT_My_Project_001_L_19700101_000000.jpg",
            FileNaming.photoFileName("My Project", 1, false, "19700101_000000", "jpg"),
        )
    }

    @Test
    fun rawNameIsFullFrameNotAspect() {
        assertEquals("TT_My_Project_001_RAW.dng", FileNaming.rawFileName("My Project", 1, null))
        assertEquals("TT_My_Project_001_RAW_19700101_000000.dng", FileNaming.rawFileName("My Project", 1, "19700101_000000"))
    }

    @Test
    fun originalNameInsertsOrigBeforeExtension() {
        assertEquals("TT_My_Project_001_P_orig.jpg", FileNaming.originalFileName("TT_My_Project_001_P.jpg"))
        assertEquals("TT_My_Project_001_L_orig.heic", FileNaming.originalFileName("TT_My_Project_001_L.heic"))
        assertEquals("noext_orig", FileNaming.originalFileName("noext"))
    }

    @Test
    fun unsafeProjectIsSanitized() {
        // Unsafe chars are stripped (not replaced with spaces): "Hello/World?" -> "HelloWorld".
        assertEquals("TT_HelloWorld_001_P.jpg", FileNaming.photoFileName("Hello/World?", 1, true, null, "jpg"))
    }
}
