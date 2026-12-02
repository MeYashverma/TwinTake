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

    /** Normalized rectangle (center + size, 0..1) of the zoomed crop inside the wide upright frame. */
    data class TrackerRect(val cx: Float, val cy: Float, val w: Float, val h: Float)

    /**
     * The tracking rectangle representing the ACTUAL visible primary crop inside the wide overview.
     * Size = true 1/zoom (floored for legibility); height derived from the primary crop aspect so the
     * rectangle matches what the user sees (9:16 tall, not a square). Center = the effective crop center
     * (0.5 + EIS/pan warp), clamped so the rectangle stays inside the wide frame. This makes the box
     * MOVE with stabilization/pan offsets and SHRINK with zoom, rather than staying fixed-center.
     */
    fun trackerRect(total: Float, centerX: Float, centerY: Float, primaryAspect: Float): TrackerRect {
        val aspect = if (primaryAspect > 0f) primaryAspect else 1f
        var w = trackerFraction(total)
        var h = w / aspect
        if (h > 1f) { h = 1f; w = h * aspect }
        if (w > 1f) { w = 1f; h = w / aspect }
        val cx = centerX.coerceIn(w / 2f, 1f - w / 2f)
        val cy = centerY.coerceIn(h / 2f, 1f - h / 2f)
        return TrackerRect(cx, cy, w, h)
    }
    fun zoomLockActive(total: Float, enabled: Boolean): Boolean =
        enabled && total >= ZOOM_LOCK_THRESHOLD
    fun sharpenStrength(total: Float): Float = when {
        total < SHARPEN_THRESHOLD -> 0f
        total >= MAX_ZOOM -> 1f
        else -> (total - SHARPEN_THRESHOLD) / (MAX_ZOOM - SHARPEN_THRESHOLD)
    }
}
