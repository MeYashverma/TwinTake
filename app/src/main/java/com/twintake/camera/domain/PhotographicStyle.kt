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

    /**
     * Apply this grade to one 0..1 RGB sample, EXACTLY mirroring the GL fragment shader in
     * gl/Shaders.kt (warmth/tint → saturation → contrast/brightness), so the saved photo matches the
     * preview (WYSIWYG). Neutral is a no-op. Used by the CPU photo processor; unit-tested for parity.
     */
    fun applyRgb(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        if (isNeutral) return Triple(r, g, b)
        var rr = r; var gg = g; var bb = b
        rr *= 1f + warmth * 0.18f
        bb *= 1f - warmth * 0.18f
        gg *= 1f + tint * 0.12f
        rr *= 1f - tint * 0.06f
        bb *= 1f - tint * 0.06f
        val luma = 0.299f * rr + 0.587f * gg + 0.114f * bb
        val sat = (1f + saturation).coerceIn(0f, 2f)
        rr = luma + (rr - luma) * sat
        gg = luma + (gg - luma) * sat
        bb = luma + (bb - luma) * sat
        val cf = 1f + contrast * 0.5f
        val bf = brightness * 0.25f
        rr = ((rr - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
        gg = ((gg - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
        bb = ((bb - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
        return Triple(rr, gg, bb)
    }

    /**
     * In-place ARGB_8888 pixel grade, allocation-free (no per-pixel boxing), identical math to
     * [applyRgb]. Used by the photo processor on a cropped bitmap's pixel array. Neutral is a no-op.
     */
    fun applyToPixels(pixels: IntArray) {
        if (isNeutral) return
        val wr = 1f + warmth * 0.18f
        val wb = 1f - warmth * 0.18f
        val tg = 1f + tint * 0.12f
        val trb = 1f - tint * 0.06f
        val sat = (1f + saturation).coerceIn(0f, 2f)
        val cf = 1f + contrast * 0.5f
        val bf = brightness * 0.25f
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            var r = ((c ushr 16) and 0xFF) / 255f
            var g = ((c ushr 8) and 0xFF) / 255f
            var b = (c and 0xFF) / 255f
            r *= wr; b *= wb
            g *= tg; r *= trb; b *= trb
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            r = luma + (r - luma) * sat
            g = luma + (g - luma) * sat
            b = luma + (b - luma) * sat
            r = ((r - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
            g = ((g - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
            b = ((b - 0.5f) * cf + 0.5f + bf).coerceIn(0f, 1f)
            val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
            val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
            val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
    }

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
