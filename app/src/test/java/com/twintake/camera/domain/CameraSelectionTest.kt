package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraSelectionTest {

    @Test
    fun photoAlwaysSingleLensAtItsOwnFacing() {
        val rear = CameraSelection.targetFor(CaptureMode.PHOTO, photoFacingFront = false, videoLensMode = LensMode.FRONT_BACK, videoFacingFront = true)
        assertEquals(LensMode.SINGLE, rear.lensMode)
        assertFalse(rear.facingFront)
        val front = CameraSelection.targetFor(CaptureMode.PHOTO, photoFacingFront = true, videoLensMode = LensMode.SINGLE, videoFacingFront = false)
        assertEquals(LensMode.SINGLE, front.lensMode)
        assertTrue(front.facingFront)
    }

    @Test
    fun videoRestoresItsOwnLensModeAndFacing() {
        val t = CameraSelection.targetFor(CaptureMode.VIDEO, photoFacingFront = false, videoLensMode = LensMode.FRONT_BACK, videoFacingFront = true)
        assertEquals(LensMode.FRONT_BACK, t.lensMode)
    }

    @Test
    fun frontBackVideoToPhotoRearRequiresReopen() {
        // The reported bug: Video Front/Back -> Photo must reopen to the rear single lens, not reuse front.
        val current = CameraTarget(LensMode.FRONT_BACK, facingFront = true)
        val target = CameraSelection.targetFor(CaptureMode.PHOTO, photoFacingFront = false, videoLensMode = LensMode.FRONT_BACK, videoFacingFront = true)
        assertTrue(CameraSelection.reopenNeeded(current, target))
        assertFalse(target.facingFront)
    }

    @Test
    fun singleSameFacingNoReopen() {
        val a = CameraTarget(LensMode.SINGLE, false)
        assertFalse(CameraSelection.reopenNeeded(a, CameraTarget(LensMode.SINGLE, false)))
    }

    @Test
    fun singleFacingChangeReopens() {
        val a = CameraTarget(LensMode.SINGLE, false)
        assertTrue(CameraSelection.reopenNeeded(a, CameraTarget(LensMode.SINGLE, true)))
    }

    @Test
    fun frontBackToFrontBackNoReopen() {
        val a = CameraTarget(LensMode.FRONT_BACK, false)
        assertFalse(CameraSelection.reopenNeeded(a, CameraTarget(LensMode.FRONT_BACK, true)))
    }

    @Test
    fun repeatedModeSwitchingIsStable() {
        // Photo rear <-> Video Front/Back repeatedly always resolves to the correct independent target.
        repeat(5) {
            val photo = CameraSelection.targetFor(CaptureMode.PHOTO, false, LensMode.FRONT_BACK, true)
            val video = CameraSelection.targetFor(CaptureMode.VIDEO, false, LensMode.FRONT_BACK, true)
            assertEquals(LensMode.SINGLE, photo.lensMode)
            assertFalse(photo.facingFront)
            assertEquals(LensMode.FRONT_BACK, video.lensMode)
        }
    }
}
