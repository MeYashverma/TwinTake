package com.twintake.camera.domain

import kotlin.math.abs

/**
 * iOS-style Photographic Styles grade (Iteration 17). A small, bounded set of color-grading
 * parameters applied in GL to the live preview AND the recording (WYSIWYG). All values are in
 * [-1, 1]; the neutral grade (all zero) leaves the image untouched.
 *
 *  - warmth:     + warmer (red up / blue down), - cooler.
 *  - tint:       + green, - magenta.
 *  - saturation: + more saturated, - toward monochrome (-1 = full mono).
 *  - contrast:   + punchier, - flatter.
 *  - brightness: + lighter (tone), - darker.
 *
 * The 2D tuner pad maps x -> warmth/color and y -> tone (brightness + a touch of contrast), matching
 * the iOS "tone / color" pad. An undertone slider maps to warmth. Presets are starting points; the
 * pad/slider add a bounded user delta on top, then everything is clamped to [-1, 1].
 */
data class StyleGrade(
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val contrast: Float = 0f,
    val brightness: Float = 0f,
) {
    fun clamped(): StyleGrade = StyleGrade(
        warmth.coerceIn(-1f, 1f), tint.coerceIn(-1f, 1f), saturation.coerceIn(-1f, 1f),
        contrast.coerceIn(-1f, 1f), brightness.coerceIn(-1f, 1f),
    )

    val isNeutral: Boolean
        get() = abs(warmth) < 1e-3f && abs(tint) < 1e-3f && abs(saturation) < 1e-3f &&
            abs(contrast) < 1e-3f && abs(brightness) < 1e-3f

    operator fun plus(o: StyleGrade): StyleGrade = StyleGrade(
        warmth + o.warmth, tint + o.tint, saturation + o.saturation,
        contrast + o.contrast, brightness + o.brightness,
    ).clamped()

    companion object {
        val NEUTRAL = StyleGrade()
    }
}

/** A named starting-point style (iOS Photographic Styles presets). */
data class StylePreset(val id: String, val label: String, val grade: StyleGrade)

object PhotographicStyle {

    val presets: List<StylePreset> = listOf(
        StylePreset("standard", "Standard", StyleGrade.NEUTRAL),
        StylePreset("amber", "Amber", StyleGrade(warmth = 0.55f, tint = -0.08f, saturation = 0.10f, brightness = 0.05f)),
        StylePreset("glow", "Glow", StyleGrade(warmth = 0.20f, saturation = 0.05f, contrast = -0.18f, brightness = 0.22f)),
        StylePreset("vibrant", "Vibrant", StyleGrade(saturation = 0.45f, contrast = 0.22f)),
        StylePreset("rich", "Rich", StyleGrade(warmth = 0.18f, saturation = 0.25f, contrast = 0.35f)),
        StylePreset("cool", "Cool", StyleGrade(warmth = -0.50f, tint = 0.05f, saturation = 0.05f)),
        StylePreset("rose", "Rose", StyleGrade(warmth = 0.15f, tint = -0.35f, saturation = 0.10f, brightness = 0.06f)),
        StylePreset("mono", "Mono", StyleGrade(saturation = -1f, contrast = 0.15f)),
    )

    fun preset(id: String): StylePreset = presets.firstOrNull { it.id == id } ?: presets[0]

    /**
     * The user delta from the 2D pad. [x] in [-1,1] -> warmth (color); [y] in [-1,1] -> tone
     * (brightness with a little contrast so "up" reads lighter AND crisper, like iOS). Bounded so a
     * full-pad drag never exceeds a tasteful grade on top of a preset.
     */
    fun padDelta(x: Float, y: Float): StyleGrade {
        val cx = x.coerceIn(-1f, 1f)
        val cy = y.coerceIn(-1f, 1f)
        return StyleGrade(
            warmth = cx * 0.5f,
            brightness = cy * 0.35f,
            contrast = cy * 0.15f,
        )
    }

    /** Undertone slider ([-1,1]) -> warmth delta. */
    fun undertoneDelta(v: Float): StyleGrade = StyleGrade(warmth = v.coerceIn(-1f, 1f) * 0.6f)

    /** Final grade = preset + pad delta + undertone delta, clamped. */
    fun resolve(presetId: String, padX: Float, padY: Float, undertone: Float): StyleGrade =
        (preset(presetId).grade + padDelta(padX, padY) + undertoneDelta(undertone)).clamped()
}
