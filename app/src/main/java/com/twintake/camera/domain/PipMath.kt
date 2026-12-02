package com.twintake.camera.domain

/**
 * Resizable picture-in-picture mini geometry (P8). The mini keeps its aspect (9:16 front / 16:9
 * single) at every size; only a uniform scale multiplier changes. Scale is bounded so the mini stays
 * usable (min) and never swallows the viewfinder or covers the controls (max). Pure + testable.
 */
object PipMath {
    const val MIN_SCALE = 0.6f
    const val MAX_SCALE = 2.2f

    fun clampScale(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    /** Apply a multiplicative pinch factor to the current scale, clamped to the bounds. */
    fun resized(current: Float, pinch: Float): Float = clampScale(current * pinch)

    /**
     * Mini width in pixels: stage width × base fraction × scale, capped so the mini never exceeds
     * [maxWidthFraction] of the stage width. Height follows from the fixed aspect (never stretched).
     */
    fun miniWidth(stageW: Float, baseFraction: Float, scale: Float, maxWidthFraction: Float): Float =
        (stageW * baseFraction * clampScale(scale)).coerceAtMost(stageW * maxWidthFraction)
}
