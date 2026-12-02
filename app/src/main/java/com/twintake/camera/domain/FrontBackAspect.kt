package com.twintake.camera.domain

/**
 * Independent preview aspect assignment for Front/Back mode (P9). Each camera's PREVIEW panel can be
 * 9:16 or 16:9 independently; the GL crops each feed to its panel's aspect (cover, never stretch), so
 * one camera's aspect never distorts the other. This is a preview/framing choice ONLY — the recorded
 * files keep their configured format (dual 9:16 by default); changing the preview layout never silently
 * changes recording resolution or orientation.
 */
enum class FrontBackAspect {
    BOTH_PORTRAIT,   // Back 9:16 · Front 9:16 (default)
    FRONT_WIDE,      // Back 9:16 · Front 16:9
    BACK_WIDE;       // Back 16:9 · Front 9:16

    fun next(): FrontBackAspect = when (this) {
        BOTH_PORTRAIT -> FRONT_WIDE
        FRONT_WIDE -> BACK_WIDE
        BACK_WIDE -> BOTH_PORTRAIT
    }

    /** Preview aspect (w/h) of the back camera panel (slot A). */
    fun backAspect(): Float = if (this == BACK_WIDE) 16f / 9f else 9f / 16f

    /** Preview aspect (w/h) of the front camera panel (slot B). */
    fun frontAspect(): Float = if (this == FRONT_WIDE) 16f / 9f else 9f / 16f

    val label: String get() = when (this) {
        BOTH_PORTRAIT -> "9:16 · 9:16"
        FRONT_WIDE -> "Back 9:16 · Front 16:9"
        BACK_WIDE -> "Back 16:9 · Front 9:16"
    }
}
