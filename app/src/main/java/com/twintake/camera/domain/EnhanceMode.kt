package com.twintake.camera.domain

/**
 * Photo enhancement control (Iteration 25, Priority 3). Deliberately simple — three honest options, not a
 * wall of sliders (the brief: "Avoid adding dozens of artificial enhancement sliders"):
 *  - [OFF]: keep the original, no processing.
 *  - [AUTO]: enhance only when it can genuinely help — high zoom, enough aligned frames, low scene motion.
 *  - [ENHANCED]: always attempt multi-frame enhancement when a usable burst exists.
 *
 * The processing is classical multi-frame SR (MultiFrameSR): it recovers measured subpixel detail and reduces
 * noise; it never fabricates texture. If the burst is unusable (too much motion, too few frames, blur) the
 * original is preserved. Pure + unit-tested.
 */
enum class EnhanceMode {
    OFF, AUTO, ENHANCED;

    val label: String get() = when (this) { OFF -> "Off"; AUTO -> "Auto"; ENHANCED -> "Enhanced" }

    companion object {
        /** Below this zoom, single-frame detail is already adequate; SR adds cost for little gain (Pixel
         *  activates Super Res Zoom only above ~1.2×; we use a conservative 1.5×). */
        const val ZOOM_THRESHOLD = 1.5f
        /** Minimum aligned frames for a worthwhile merge. */
        const val MIN_FRAMES = 3
        /** Upper bound to keep memory/latency in check on an 8 GB device (research: gains plateau ~7 bright,
         *  up to ~15 low-light; we cap at 12 for a safe memory/thermal budget). */
        const val MAX_FRAMES = 12

        /**
         * Whether to run enhancement. [motion] is a 0..1 scene-motion estimate (fraction of rejected tiles);
         * high motion means alignment is unreliable, so AUTO declines (keeps the original) rather than risk
         * ghosting. ENHANCED still requires the minimum usable frames.
         */
        fun shouldEnhance(mode: EnhanceMode, zoom: Float, usableFrames: Int, motion: Float): Boolean = when (mode) {
            OFF -> false
            ENHANCED -> usableFrames >= MIN_FRAMES
            AUTO -> zoom >= ZOOM_THRESHOLD && usableFrames >= MIN_FRAMES && motion <= 0.35f
        }

        /** Recommended burst length: more frames in low light (noise keeps benefiting), fewer in bright light. */
        fun recommendedFrames(zoom: Float, lowLight: Boolean): Int {
            if (zoom < ZOOM_THRESHOLD) return 1
            val n = if (lowLight) MAX_FRAMES else 7
            return n.coerceIn(MIN_FRAMES, MAX_FRAMES)
        }

        fun fromName(name: String?): EnhanceMode = when (name) {
            "OFF" -> OFF; "ENHANCED" -> ENHANCED; "AUTO" -> AUTO; else -> AUTO
        }
    }
}
