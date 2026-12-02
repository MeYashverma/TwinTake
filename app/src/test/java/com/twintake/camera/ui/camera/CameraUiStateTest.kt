package com.twintake.camera.ui.camera

import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.PhotoSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Iteration 23 (P2/P4): the active camera facing and Front/Back layout are derived from the mode +
 * the mode-specific facing, so PHOTO never inherits the VIDEO Front/Back configuration (and vice versa).
 * The PIP/Split toggle is reversible indefinitely. These are pure state assertions (no camera hardware).
 */
class CameraUiStateTest {

    @Test
    fun photoUsesPhotoFacingNotVideoFacing() {
        // VIDEO Front/Back (video facing = front), then switch to PHOTO with photo facing = rear.
        val s = CameraUiState(
            mode = CaptureMode.PHOTO,
            lensMode = LensMode.FRONT_BACK,   // leftover video config must NOT leak into photo
            facingFront = true,
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = false)),
        )
        assertFalse("photo shows the photo-selected rear camera", s.activeFacingFront)
        assertFalse("photo is never Front/Back", s.activeFrontBack)
    }

    @Test
    fun photoFrontIsIndependentOfVideo() {
        val s = CameraUiState(
            mode = CaptureMode.PHOTO,
            facingFront = false,              // video rear
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = true)),
        )
        assertTrue(s.activeFacingFront)
        assertFalse(s.activeFrontBack)
    }

    @Test
    fun videoFrontBackIsIndependentOfPhoto() {
        val s = CameraUiState(
            mode = CaptureMode.VIDEO,
            lensMode = LensMode.FRONT_BACK,
            facingFront = true,
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = false)),
        )
        assertTrue(s.activeFrontBack)
        assertTrue(s.activeFacingFront)
    }

    @Test
    fun videoSingleUsesVideoFacing() {
        val s = CameraUiState(
            mode = CaptureMode.VIDEO, lensMode = LensMode.SINGLE, facingFront = false,
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = true)),
        )
        assertFalse(s.activeFacingFront)
        assertFalse(s.activeFrontBack)
    }

    @Test
    fun modeSwitchBackAndForthRestoresEachConfig() {
        val videoFB = CameraUiState(
            mode = CaptureMode.VIDEO, lensMode = LensMode.FRONT_BACK, facingFront = true,
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = false)),
        )
        assertTrue(videoFB.activeFrontBack)
        val toPhoto = videoFB.copy(mode = CaptureMode.PHOTO)
        assertFalse("photo restores rear", toPhoto.activeFacingFront)
        assertFalse(toPhoto.activeFrontBack)
        val backToVideo = toPhoto.copy(mode = CaptureMode.VIDEO)
        assertTrue("video restores Front/Back", backToVideo.activeFrontBack)
        assertTrue(backToVideo.activeFacingFront)
    }

    @Test
    fun pipToggleIsReversibleIndefinitely() {
        var layout = PreviewLayout.PIP
        val seen = mutableListOf(layout)
        repeat(10) { layout = layout.toggled(); seen.add(layout) }
        // Alternates every toggle and returns to PIP — never stuck in Split (the P4 re-enable bug).
        assertEquals(PreviewLayout.PIP, layout)
        assertTrue(seen.contains(PreviewLayout.SPLIT))
        assertTrue(seen.contains(PreviewLayout.PIP))
        assertEquals(PreviewLayout.SPLIT, PreviewLayout.PIP.toggled())
        assertEquals(PreviewLayout.PIP, PreviewLayout.SPLIT.toggled())
    }

    @Test
    fun pipToggleDoesNotChangeCameraSelection() {
        val s = CameraUiState(
            mode = CaptureMode.PHOTO,
            photo = PhotoUiState(settings = PhotoSettings(photoFacingFront = true)),
            layout = PreviewLayout.PIP,
        )
        val toggled = s.copy(layout = s.layout.toggled())
        assertEquals(PreviewLayout.SPLIT, toggled.layout)
        assertEquals("camera selection unchanged by layout toggle", s.activeFacingFront, toggled.activeFacingFront)
        assertEquals(s.photo.settings.photoFacingFront, toggled.photo.settings.photoFacingFront)
    }
}
