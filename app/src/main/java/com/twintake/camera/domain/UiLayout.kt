package com.twintake.camera.domain

/**
 * Adaptive camera-UI layout decisions (Iteration 24, P4). Pure + unit-tested.
 *
 * Decisions are driven by the ACTUAL available window dimensions (dp) and aspect — not a portrait/
 * landscape boolean and not hardcoded device models — so phones, foldables and tablets all get a sensible
 * arrangement. Width breakpoints follow the Material WindowSizeClass convention (600 / 840 dp).
 *
 * Portrait keeps the proven hierarchy (top controls · large preview · bottom controls). Landscape uses
 * SIDE RAILS (left: capture context; right: shutter/zoom/mode) around a maximized central preview, so the
 * viewfinder stays large and controls are never squeezed into a narrow strip. Both landscape directions
 * work because the decision depends only on width/height, not on which landscape rotation.
 */
object UiLayout {

    enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

    enum class Mode {
        /** Phone portrait: top bar · preview · bottom controls (existing experience). */
        PORTRAIT,
        /** Phone landscape: compact left/right rails around a wide preview. */
        LANDSCAPE_RAILS,
        /** Tablet / foldable landscape: spacious rails, larger controls. */
        LANDSCAPE_EXPANDED,
        /** Tablet portrait: same hierarchy as PORTRAIT with larger controls / margins. */
        PORTRAIT_EXPANDED,
    }

    data class Decision(
        val mode: Mode,
        val widthClass: WidthClass,
        val isLandscape: Boolean,
        /** Suggested width of each landscape control rail (dp). 0 in portrait. */
        val railWidthDp: Int,
        /** Suggested shutter diameter (dp). */
        val shutterSizeDp: Int,
        /** Manual controls open as a side panel (landscape) vs a bottom drawer (portrait). */
        val manualAsSidePanel: Boolean,
    )

    fun widthClass(widthDp: Float): WidthClass = when {
        widthDp < 600f -> WidthClass.COMPACT
        widthDp < 840f -> WidthClass.MEDIUM
        else -> WidthClass.EXPANDED
    }

    fun decide(widthDp: Float, heightDp: Float): Decision {
        val landscape = widthDp > heightDp
        val wc = widthClass(widthDp)
        // "Expanded" means a genuinely large screen (tablet / open foldable), NOT just a phone rotated to
        // landscape (which is wide but short). Use the SHORTER side so a landscape phone keeps compact
        // rails while a tablet gets spacious ones. Both landscape directions resolve identically.
        val expanded = minOf(widthDp, heightDp) >= 600f
        return if (landscape) {
            Decision(
                mode = if (expanded) Mode.LANDSCAPE_EXPANDED else Mode.LANDSCAPE_RAILS,
                widthClass = wc,
                isLandscape = true,
                railWidthDp = if (expanded) 104 else 80,
                shutterSizeDp = if (expanded) 80 else 68,
                manualAsSidePanel = true,
            )
        } else {
            Decision(
                mode = if (expanded) Mode.PORTRAIT_EXPANDED else Mode.PORTRAIT,
                widthClass = wc,
                isLandscape = false,
                railWidthDp = 0,
                shutterSizeDp = if (expanded) 92 else 84,
                manualAsSidePanel = false,
            )
        }
    }

    /**
     * Clamp a floating PIP/guide window origin so it stays fully inside the preview stage after an
     * orientation/layout change (P6). Keeps the window's size; only repositions. Pure + tested.
     */
    fun clampWindowOrigin(x: Float, y: Float, winW: Float, winH: Float, stageW: Float, stageH: Float): Pair<Float, Float> {
        val maxX = (stageW - winW).coerceAtLeast(0f)
        val maxY = (stageH - winH).coerceAtLeast(0f)
        return x.coerceIn(0f, maxX) to y.coerceIn(0f, maxY)
    }
}
