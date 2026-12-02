package com.twintake.camera.gl

import com.twintake.camera.domain.CropGeometry

/** Immutable snapshot of everything the renderer needs for one frame. Set from any thread. */
data class RenderParams(
    val sensorW: Int = 1920,
    val sensorH: Int = 1440,
    val portraitCrop: CropGeometry.Rect = CropGeometry.portraitCrop(1920, 1440),
    val landscapeCrop: CropGeometry.Rect = CropGeometry.landscapeCrop(1920, 1440),
    val rotationPortrait: Int = 90,
    val rotationLandscape: Int = 90,
    val glScale: Float = 1f,
    val eisDx: Float = 0f,
    val eisDy: Float = 0f,
    val eisInset: Float = 0f,   // crop headroom reserved so the EIS warp never exposes edges
    val rollDeg: Float = 0f,
    val mirror: Boolean = false,
    val blur: Float = 0f,
    val sharpen: Float = 0f,
    val landscapeEnabled: Boolean = true,
    // Front/Back: two separate files (back -> portrait encoder, front -> landscape encoder).
    val frontBackMode: Boolean = false,
    val frontMirror: Boolean = true,
    val frontRotation: Int = 270,
    // Per-device rotation calibration (deg), always applied on top of the computed orientation.
    val rotationOffset: Int = 0,
    // Preview-only wide-angle zoom tracker shown past the zoom threshold.
    val trackerActive: Boolean = false,
    val trackerZoomFraction: Float = 1f,   // 1/zoom: size of the zoomed region inside the wide feed
    // PiP expand/swap: B becomes the main view; the tracker follows the main surface.
    val previewSwapped: Boolean = false,
)
