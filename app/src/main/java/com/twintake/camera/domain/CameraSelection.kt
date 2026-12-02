package com.twintake.camera.domain

/**
 * Independent camera selection per capture mode (P2, Iteration 23). Photo always uses a single lens at
 * its OWN persisted facing; video keeps its own lens mode (Single / Front-Back) and facing. Switching
 * modes must restore the correct configuration — Video Front/Back must never leak its front primary
 * into Photo. Selection is by facing, never a hardcoded camera id (ids differ across devices).
 */
data class CameraTarget(val lensMode: LensMode, val facingFront: Boolean)

object CameraSelection {

    /** The camera configuration a mode should use, from its own persisted state. */
    fun targetFor(
        mode: CaptureMode,
        photoFacingFront: Boolean,
        videoLensMode: LensMode,
        videoFacingFront: Boolean,
    ): CameraTarget =
        if (mode == CaptureMode.PHOTO) CameraTarget(LensMode.SINGLE, photoFacingFront)
        else CameraTarget(videoLensMode, videoFacingFront)

    /**
     * Whether switching from [current] to [target] requires reopening the camera device(s). A change
     * between Single and Front/Back changes the open device set, so it must reopen. Single→Single only
     * reopens when the facing changes. Front/Back→Front/Back keeps the same concurrent pair (no reopen).
     */
    fun reopenNeeded(current: CameraTarget, target: CameraTarget): Boolean {
        if (current.lensMode != target.lensMode) return true
        if (target.lensMode == LensMode.SINGLE) return current.facingFront != target.facingFront
        return false
    }
}
