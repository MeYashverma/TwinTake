package com.twintake.camera.domain

/**
 * Orientation-aware UI helpers (Iteration 25, Priority 2). Pure + unit-tested.
 *
 * TwinTake keeps FIVE orientation concepts separate (see docs/ORIENTATION-UX.md):
 *  1. Physical device orientation — the gravity bucket from OrientationEventListener, hysteresis-stabilized
 *     by [Orientation.quarterTurnsStable] so jitter near a 45° boundary never flips the UI.
 *  2. Sensor orientation — the fixed SENSOR_ORIENTATION per lens (hardware mounting).
 *  3. Preview orientation — display rotation + sensor → the upright shader rotation (WYSIWYG).
 *  4. UI layout orientation — [UiLayout.decide] from the actual window width/height (portrait vs rails).
 *  5. Recorded-video orientation — encoder dimensions + upright crop, locked at record start.
 *
 * Priority 2 adds the per-CONTROL icon rotation on top of the existing adaptive layout: the layout reflows
 * (Iter 24) AND each glyph rotates individually so it stays readable as the device turns — the whole UI is
 * never rotated as one block. [iconRotationDeg] maps the stabilized device quarter-turns to that glyph angle.
 */
object UiOrientation {

    /**
     * Per-icon rotation (degrees clockwise) for the hysteresis-stabilized device [quarterTurns].
     *
     * The bucket convention comes from [Orientation.quarterTurnsFor]: 0 = natural portrait (top up),
     * 3 = device turned 90° clockwise (top to the right), 2 = upside-down, 1 = 270° (top to the left).
     * A glyph must turn WITH the device to stay upright to the user, so the angle is the device's clockwise
     * rotation: 0→0°, 3→90°, 2→180°, 1→270°. In portrait (bucket 0) icons are upright; in either landscape
     * the layout has already reflowed to side rails and the glyphs rotate 90°/270° to face the device top.
     *
     * NOTE: the rotation SIGN/direction is a visual convention to confirm on the CPH2731 (docs label this
     * [implemented, needs device]); the mechanism (individual animated glyphs, no whole-UI rotation) is fixed.
     */
    fun iconRotationDeg(quarterTurns: Int): Float = when (quarterTurns) {
        0 -> 0f
        3 -> 90f
        2 -> 180f
        1 -> 270f
        else -> 0f
    }

    /**
     * Shortest signed angular delta (−180..180) from [from] to [to], wrapping at 360. Used to animate icon
     * rotation the short way round (e.g. 270°→0° animates +90°, not −270°) so transitions never spin wildly.
     */
    fun shortestDelta(from: Float, to: Float): Float {
        val d = (to - from) % 360f
        return ((d + 540f) % 360f) - 180f
    }

    /** True when the device is in a landscape bucket (either direction) — icons rotate, layout uses rails. */
    fun isLandscapeBucket(quarterTurns: Int): Boolean = quarterTurns == 1 || quarterTurns == 3
}
