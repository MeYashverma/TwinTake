package com.twintake.camera.domain

/**
 * Dedicated video-stabilization modes (Iteration 25, Priority 1), modeled on the OEM behavior studied in
 * docs/ITER25-RESEARCH.md:
 *  - Samsung Super Steady (strong software EIS) vs Super Steady with Horizontal Lock (full 360° level).
 *  - Google Pixel Standard / Locked / Active (Active keeps the frame level, capped resolution).
 *  - vivo standard stabilization vs 360° Horizon Level Stabilization.
 *
 * TwinTake exposes three honest, distinct behaviors rather than one "stabilization" toggle:
 *  - [OFF]: no software stabilization (hardware OIS/EIS may still run unless the user disables it).
 *  - [STANDARD]: everyday electronic stabilization for hand shake, with the existing small-angle horizon
 *    leveling inside the crop margin (the pre-Iteration-25 behavior — unchanged, no extra crop).
 *  - [HORIZON_LOCK]: keep the horizon level through a FULL device rotation by counter-rotating a crop
 *    window inside the whole-sensor buffer (HorizonLock geometry). Costs a dynamic crop that grows with
 *    the roll angle; this is the pro mode and is opt-in.
 *
 * The enum is the single source of truth in settings; the legacy `stabilization` / `horizonLock` booleans
 * are derived from it so the existing pipeline keeps working. Pure + unit-tested.
 */
enum class StabilizationMode {
    OFF,
    STANDARD,
    HORIZON_LOCK;

    /** Whether any software stabilization path is active. */
    val active: Boolean get() = this != OFF

    /** Legacy "stabilization" flag (software EIS allowed). */
    val stabilization: Boolean get() = this != OFF

    /** Small-angle horizon leveling inside the crop (STANDARD and HORIZON_LOCK both level). */
    val leveling: Boolean get() = this != OFF

    /** Full-range counter-rotation + dynamic crop (the pro mode). */
    val fullHorizon: Boolean get() = this == HORIZON_LOCK

    /** Short user-facing label for the mode selector / HUD indicator. */
    val label: String get() = when (this) {
        OFF -> "Off"
        STANDARD -> "Standard"
        HORIZON_LOCK -> "Horizon Lock"
    }

    companion object {
        /**
         * Migrate from the legacy booleans. The old `horizonLock` was only small-angle leveling, which is
         * now part of STANDARD, so a legacy `horizonLock = true` maps to STANDARD (NOT the new full-range
         * mode) — upgraders keep their familiar framing and opt into Horizon Lock explicitly.
         */
        fun fromLegacy(stabilization: Boolean, @Suppress("UNUSED_PARAMETER") horizonLock: Boolean): StabilizationMode =
            if (stabilization) STANDARD else OFF

        fun fromName(name: String?): StabilizationMode = when (name) {
            "OFF" -> OFF
            "HORIZON_LOCK" -> HORIZON_LOCK
            "STANDARD" -> STANDARD
            else -> STANDARD
        }
    }
}
