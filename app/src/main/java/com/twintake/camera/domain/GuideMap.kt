package com.twintake.camera.domain

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Exact preview-crop geometry shared by the Samsung-style zoom guide map and tap-to-focus.
 *
 * Everything here is derived from the SAME sampler chain the GL renderer actually uses
 * (TexTransform.build + drawCoverClip), so the guide rectangle and the focus region reflect the
 * REAL visible framing — never an invented center or a naive 1/zoom box:
 *
 *   guard inset -> digital zoom (glScale) -> EIS warp (dx/dy) -> horizon roll -> cover viewport
 *   clip (window aspect + overscan) -> overview cover-fit.
 *
 * The wide overview is genuine: while the tracker is active the ViewModel pins the hardware zoom at
 * its minimum, so the single camera texture IS the widest live feed; the primary zoom is digital on
 * that same texture. No second stream, no fake overview, no gyro-fabricated position.
 *
 * Coordinate conventions:
 *  - "upright" space = the full sensor frame after the shader's upright rotation, y UP (GL), 0..1.
 *  - the guide rect is returned in overview-window space, y UP (matches drawGuideMap's GL coords).
 *  - tapToSensor returns sensor active-array coords, y DOWN (MeteringRectangle convention).
 */
object GuideMap {

    private val FULL = CropGeometry.Rect(0f, 0f, 1f, 1f)

    /**
     * Fraction of the virtual-viewport quad that the window actually shows on each axis. The cover
     * viewport overflows the window on the longer axis; overscan shrinks the visible fraction on BOTH
     * axes (uniform zoom-in for the EIS/roll edge guard). Mirrors drawCoverClip exactly.
     */
    fun windowFractions(fullAspect: Float, windowAspect: Float, overscan: Float): Pair<Float, Float> {
        val fa = if (fullAspect > 0f) fullAspect else 1f
        val wa = if (windowAspect > 0f) windowAspect else 1f
        val os = overscan.coerceAtLeast(1f)
        return if (fa < wa) (1f / os) to (fa / wa / os)
        else (wa / fa / os) to (1f / os)
    }

    /**
     * Maximum intentional crop-center offset (upright normalized) at a given total [zoom], so the
     * digital crop never leaves the guarded wide feed. At 1x the crop fills the frame (no pan room);
     * at high zoom the tiny crop can move almost anywhere. A 0.10 safety margin keeps the EIS/edge
     * guard intact (no black edges when panning).
     */
    fun maxPan(zoom: Float): Float =
        (0.5f - 0.5f / zoom.coerceAtLeast(1f) - 0.10f).coerceAtLeast(0f)

    /** Clamp a pan offset to the available room at [zoom]. */
    fun clampPan(pan: Float, zoom: Float): Float {
        val m = maxPan(zoom)
        return pan.coerceIn(-m, m)
    }

    /** Rotate a vector by [deg] (CCW, y-up space). */
    private fun rotate(deg: Float, x: Float, y: Float): Pair<Float, Float> {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        return (c * x - s * y) to (s * x + c * y)
    }

    /**
     * The TRUE effective primary crop inside the wide overview (overview-normalized, y UP).
     *
     * @param shaderRotationDeg the rotation the shader actually applies (Orientation.appliedRotation)
     * @param aspectRotationDeg the rotation used for the upright aspect (Orientation.aspectRotation)
     * @param glScale           digital crop scale (1/digitalZoom); 1 = no digital zoom
     * @param guardInset        the sampler edge-guard inset actually used by drawCoverClip
     * @param eisDx/eisDy       the published EIS warp in sensor space (0 when hardware-only)
     * @param rollDeg           the published horizon roll
     * @param mirror            front mirroring (flips the crop center horizontally)
     * @param windowAspect      primary preview window w/h
     * @param overscan          the same coverOverscan drawCoverClip applied
     * @param overviewAspect    overview inset w/h (its own cover-fit of the upright frame)
     */
    fun effectiveCrop(
        sensorW: Int, sensorH: Int,
        shaderRotationDeg: Int, aspectRotationDeg: Int,
        glScale: Float, guardInset: Float,
        eisDx: Float, eisDy: Float, rollDeg: Float, mirror: Boolean,
        windowAspect: Float, overscan: Float, overviewAspect: Float,
    ): ZoomModel.TrackerRect {
        val fullAspect = CropGeometry.screenAspect(FULL, sensorW, sensorH, aspectRotationDeg)
        val (fx, fy) = windowFractions(fullAspect, windowAspect, overscan)
        val g = guardInset.coerceIn(0f, 0.5f)
        val scale = (1f - g) * glScale.coerceAtLeast(0.001f)
        // Half-extents of the visible region in upright space, before roll.
        val ex = scale * fx / 2f
        val ey = scale * fy / 2f
        // Horizon roll tilts the region; use its axis-aligned bounding box so the guide always
        // contains the full visible frame.
        val r = Math.toRadians(rollDeg.toDouble())
        val c = abs(cos(r)).toFloat(); val s = abs(sin(r)).toFloat()
        val ax = c * ex + s * ey
        val ay = s * ex + c * ey
        // The warp is added in sensor space; de-rotate by the shader's upright rotation to express it
        // in upright space. This is the REAL framing shift, not an arbitrary gyro offset.
        val (wdx, wdy) = rotate(-shaderRotationDeg.toFloat(), eisDx, eisDy)
        var cx = 0.5f + wdx
        var cy = 0.5f + wdy
        if (mirror) cx = 1f - cx
        // Map upright -> overview through the overview's own cover-fit (U = su*(q-.5)+.5 => invert).
        val (su, sv) = CropGeometry.coverUvScale(fullAspect, overviewAspect)
        cx = (cx - 0.5f) / su + 0.5f
        cy = (cy - 0.5f) / sv + 0.5f
        var w = (2f * ax / su).coerceIn(0.004f, 1f)
        var h = (2f * ay / sv).coerceIn(0.004f, 1f)
        // Keep the box inside the overview (clamped, never shifted off the true center by more than
        // needed to stay visible at the edge).
        cx = cx.coerceIn(w / 2f, 1f - w / 2f)
        cy = cy.coerceIn(h / 2f, 1f - h / 2f)
        return ZoomModel.TrackerRect(cx, cy, w, h)
    }

    /**
     * Map a tap on the primary preview window (normalized, y DOWN from Compose) to sensor active-array
     * coordinates (y DOWN) for CONTROL_AF/AE_REGIONS. Applies the exact forward sampler chain:
     * window->quad (cover fraction) -> zoom/roll/warp -> upright rotation -> sensor Y-flip.
     *
     * Assumes the SurfaceTexture transform is the usual Y-flip (non-baked HAL). On baked-rotation
     * HALs the shader skips the sensor rotation; pass the shader's effective rotation accordingly.
     */
    fun tapToSensor(
        nx: Float, ny: Float,
        sensorW: Int, sensorH: Int,
        shaderRotationDeg: Int, aspectRotationDeg: Int,
        glScale: Float, guardInset: Float,
        eisDx: Float, eisDy: Float, rollDeg: Float, mirror: Boolean,
        windowAspect: Float, overscan: Float,
    ): Pair<Float, Float> {
        val fullAspect = CropGeometry.screenAspect(FULL, sensorW, sensorH, aspectRotationDeg)
        val (fx, fy) = windowFractions(fullAspect, windowAspect, overscan)
        val qx = (nx - 0.5f) * fx          // quad offset, y UP
        val qy = (0.5f - ny) * fy
        val theta = Math.toRadians((shaderRotationDeg + rollDeg).toDouble())
        val c = cos(theta).toFloat(); val s = sin(theta).toFloat()
        val scale = (1f - guardInset.coerceIn(0f, 0.5f)) * glScale.coerceAtLeast(0.001f)
        val sign = if (mirror) -1f else 1f
        val px = 0.5f + eisDx + sign * scale * (c * qx - s * qy)
        val py = 0.5f + eisDy + scale * (s * qx + c * qy)
        // pre-ST y-up -> sensor y-down (the ST matrix supplies the buffer Y-flip).
        return px.coerceIn(0f, 1f) to (1f - py).coerceIn(0f, 1f)
    }
}
