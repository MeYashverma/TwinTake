package com.twintake.camera.domain

import kotlin.math.ln
import kotlin.math.pow

/**
 * Zoom model: one continuous 0.5x..100x value split into a hardware part (CONTROL_ZOOM_RATIO,
 * which also switches physical lenses on logical cameras) and a digital GL-crop part beyond the
 * hardware maximum. Below API 30 hardwareMin/hardwareMax are both 1 (crop-region fallback).
 */
data class ZoomRange(val min: Float, val max: Float) {
    init {
        require(min > 0f && max >= min)
    }

    fun clamp(zoom: Float): Float = zoom.coerceIn(min, max)

    /** Logarithmic dial: position 0..1 maps to min..max so equal drags feel equal. */
    fun dialToZoom(position: Float): Float {
        val p = position.coerceIn(0f, 1f)
        return min * (max / min).toDouble().pow(p.toDouble()).toFloat()
    }

    fun zoomToDial(zoom: Float): Float {
        val z = clamp(zoom)
        if (max == min) return 0f
        return (ln((z / min).toDouble()) / ln((max / min).toDouble())).toFloat()
    }
}

data class ZoomSplit(val hardware: Float, val digital: Float) {
    /** GL crop scale about the crop center (1 = no digital crop). */
    val glCropScale: Float get() = 1f / digital
}

object ZoomModel {
    const val MAX_ZOOM = 100f
    const val PIP_TRACKER_THRESHOLD = 15f
    const val ZOOM_LOCK_THRESHOLD = 50f
    const val SHARPEN_THRESHOLD = 10f
    val PRESETS = listOf(1f, 2f, 5f, 10f, 30f, 100f)

    /**
     * Dynamic zoom guide (P1, Iteration 23). The guide engages early so it communicates framing as zoom
     * rises from low→high, not only past 15x. In the guide zone the sensor feed is kept WIDE (hardware
     * at min) and zoom is carried digitally in GL, so the overview is the genuine wide scene. On the
     * digital-only target device this costs no optical quality. Hysteresis prevents boundary flicker.
     */
    const val GUIDE_THRESHOLD = 2f
    const val GUIDE_RELEASE = 1.7f

    /** Hysteresis-aware guide activation: engage at [GUIDE_THRESHOLD], release below [GUIDE_RELEASE]. */
    fun guideActive(total: Float, wasActive: Boolean): Boolean =
        if (wasActive) total >= GUIDE_RELEASE else total >= GUIDE_THRESHOLD

    /**
     * @param total user-facing zoom (dial range min..MAX_ZOOM)
     * @param hardwareMin CONTROL_ZOOM_RATIO_RANGE lower bound (0.5 on ultrawide logical cameras)
     * @param hardwareMax CONTROL_ZOOM_RATIO_RANGE upper bound (optical+digital the HAL offers)
     */
    fun split(total: Float, hardwareMin: Float, hardwareMax: Float): ZoomSplit {
        val z = total.coerceIn(hardwareMin, MAX_ZOOM)
        val hardware = z.coerceAtMost(hardwareMax).coerceAtLeast(hardwareMin)
        val digital = (z / hardware).coerceAtLeast(1f)
        return ZoomSplit(hardware, digital)
    }

    fun presetsFor(range: ZoomRange): List<Float> =
        PRESETS.filter { it >= range.min && it <= range.max }

    fun showPipTracker(total: Float): Boolean = total >= PIP_TRACKER_THRESHOLD

    /**
     * Size of the yellow tracking rectangle as a fraction of the wide mini-viewfinder, equal to the
     * TRUE zoomed region (1/zoom) so it shrinks proportionally as zoom rises. A small floor keeps it
     * visible at 50x-100x (where 1/zoom would be a couple of pixels); a ceiling keeps it sane near the
     * 15x threshold. High-contrast outline + crosshair in the renderer keep it legible at the floor.
     */
    fun trackerFraction(total: Float): Float =
        (1f / total.coerceAtLeast(1f)).coerceIn(0.02f, 0.5f)

    /** Normalized rectangle (center + size, 0..1) of the zoomed crop inside the wide upright frame.
     *  Computed by [GuideMap.effectiveCrop] from the real sampler chain — not a centered 1/zoom box. */
    data class TrackerRect(val cx: Float, val cy: Float, val w: Float, val h: Float)

    fun zoomLockActive(total: Float, enabled: Boolean): Boolean =
        enabled && total >= ZOOM_LOCK_THRESHOLD
    fun sharpenStrength(total: Float): Float = when {
        total < SHARPEN_THRESHOLD -> 0f
        total >= MAX_ZOOM -> 1f
        else -> (total - SHARPEN_THRESHOLD) / (MAX_ZOOM - SHARPEN_THRESHOLD)
    }

    /**
     * Baseline detail sharpening for the GL video feed (Iteration 20). The camera's SurfaceTexture
     * stream lacks the ISP's native output sharpening, so at 1x the recording looked soft ("not original
     * quality"). A gentle floor restores natural crispness at every zoom, then ramps to full strength for
     * high digital zoom. Applied to preview AND recording (WYSIWYG). Kept low to avoid halos/noise.
     */
    const val BASELINE_SHARPEN = 0.15f
    fun outputSharpen(total: Float): Float = BASELINE_SHARPEN + (1f - BASELINE_SHARPEN) * sharpenStrength(total)
}
