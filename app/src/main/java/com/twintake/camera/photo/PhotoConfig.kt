package com.twintake.camera.photo

import com.twintake.camera.domain.CropGeometry
import com.twintake.camera.domain.PhotoAspects
import com.twintake.camera.domain.PhotoFlash
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoSize
import com.twintake.camera.domain.StyleGrade

/**
 * Resolved configuration for ONE photo capture. Built by the ViewModel from PhotoSettings + probed
 * capabilities + the live zoom/orientation state, so the still matches the viewfinder. Shared by the
 * capture engine (request parameters) and the processor (crop/grade/orientation).
 */
data class PhotoConfig(
    val captureSize: PhotoSize,
    val format: PhotoFormat,
    val rawEnabled: Boolean,
    /** Sensor RAW output size (largest RAW_SENSOR) when RAW is enabled; null otherwise. */
    val rawSize: PhotoSize? = null,
    val aspects: PhotoAspects,
    val flash: PhotoFlash,
    val sensorOrientation: Int,
    val front: Boolean,
    val mirrorFront: Boolean,
    val quarterTurns: Int,
    val displayRotationDeg: Int,
    /** Digital-zoom crop scale (1/digital, ≤1). Hardware zoom is applied on the capture request. */
    val glScale: Float = 1f,
    /** Upright-normalized pan (guide-map range); 0 = center. */
    val panX: Float = 0f,
    val panY: Float = 0f,
    val style: StyleGrade = StyleGrade.NEUTRAL,
    val keepOriginal: Boolean = true,
    val jpegQuality: Int = 95,
    /** Multi-frame enhancement mode (Off/Auto/Enhanced). */
    val enhance: com.twintake.camera.domain.EnhanceMode = com.twintake.camera.domain.EnhanceMode.OFF,
    /** Number of frames to capture for enhancement (1 = ordinary single-frame capture). */
    val burstFrames: Int = 1,
    /** Total display zoom (hardware × digital) at capture, for the enhancement zoom gate. */
    val totalZoom: Float = 1f,
) {
    /** Clockwise rotation that makes the sensor frame upright for the current device orientation. */
    val uprightRotation: Int
        get() = CropGeometry.outputRotation(sensorOrientation, front, quarterTurns, displayRotationDeg)
}
