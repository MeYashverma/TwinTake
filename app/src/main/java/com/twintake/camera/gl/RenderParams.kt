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
    // Camera SENSOR_ORIENTATION (back + front). Needed so that when a HAL bakes the sensor rotation into
    // the SurfaceTexture transform, the shader still applies the DEVICE rotation (desired − sensor) and the
    // preview turns with the display instead of staying stuck 90° off in landscape (Iteration 24 fix).
    val sensorOrientation: Int = 90,
    val frontSensorOrientation: Int = 270,
    val glScale: Float = 1f,
    val eisDx: Float = 0f,
    val eisDy: Float = 0f,
    val eisInset: Float = 0f,   // crop headroom reserved so the EIS warp never exposes edges
    val rollDeg: Float = 0f,
    // Full-range Horizon Lock (Iteration 25): when true, [rollDeg] is the continuous, unclamped counter-roll
    // and the renderer zooms the cover viewport by HorizonLock.cropScale so the rotated window stays covered
    // at any angle. When false, [rollDeg] is the small clamped leveling and no extra crop is applied.
    val horizonLock: Boolean = false,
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
    // Preview-only wide-angle zoom guide map shown past the zoom threshold (top-right of the main
    // view). The rectangle is computed in the renderer from the REAL sampler chain (GuideMap), so no
    // fabricated center/size is published here — only whether the map is active.
    val trackerActive: Boolean = false,
    // Target capture frame rate, used only for GL frame-drop estimation in diagnostics (P1).
    val fps: Int = 30,
    // Intentional digital-crop center offset in UPRIGHT normalized space (tap-to-recenter on the guide
    // map, P2). Applied to BOTH preview and recording (WYSIWYG); clamped by the ViewModel so the crop
    // never leaves the wide feed. 0 = centered. Distinct from the EIS warp (stabilization).
    val panX: Float = 0f,
    val panY: Float = 0f,
    // Photographic Styles grade (Iteration 17), applied to preview AND recording (WYSIWYG).
    val style: com.twintake.camera.domain.StyleGrade = com.twintake.camera.domain.StyleGrade.NEUTRAL,
)
