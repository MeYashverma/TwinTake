package com.twintake.camera.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.Resolution
import com.twintake.camera.domain.StabilizationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "twintake_settings")

/** Persisted user preferences + last-used format/manual state. */
data class AppSettings(
    val autoShowReview: Boolean = true,
    val saveToGallery: Boolean = true,
    /** Dedicated stabilization mode (Iteration 25): Off / Standard / Horizon Lock. The single source of
     *  truth; the legacy [stabilization] / [horizonLock] flags below are derived from it on decode. */
    val stabilizationMode: StabilizationMode = StabilizationMode.STANDARD,
    val stabilization: Boolean = true,
    val ultraStabilization: Boolean = false,
    /** Extra software gyro EIS on top of hardware stabilization. Off by default so the device's built-in
     *  OIS + EIS runs cleanly (rock-steady, no custom-gyro jitter). Auto-used as a fallback when the lens
     *  has no hardware video/preview stabilization. */
    val softwareEis: Boolean = false,
    val audioMeter: Boolean = true,
    val mirrorFront: Boolean = true,
    val keepManualControls: Boolean = false,
    val dateTimeInFilenames: Boolean = true,
    val overlayGrid: Boolean = false,
    val overlayCrosshair: Boolean = false,
    val overlayLevel: Boolean = true,
    val overlayFraming: Boolean = true,
    val horizonLock: Boolean = true,
    val zoomLock: Boolean = false,
    /** Extra clockwise rotation applied to preview + recordings (device calibration). 0 = auto. */
    val rotationOffset: Int = 0,
    val timelapseSpeed: Int = 30,
    val countdownSeconds: Int = 0,
    val theme: String = "system",
    val teleprompterText: String = "",
    val teleprompterSpeed: Float = 1f,
    val currentProject: String = "My Project",
    // Last-used capture format.
    val portraitRes: Resolution = Resolution.HD,
    val landscapeRes: Resolution? = Resolution.HD,
    val fps: Int = 30,
    val lensMode: LensMode = LensMode.SINGLE,
    val facingFront: Boolean = false,
    // Persisted manual controls (only applied when keepManualControls is on).
    val savedManual: ManualState = ManualState(),
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val autoReview = booleanPreferencesKey("auto_review")
        val gallery = booleanPreferencesKey("gallery")
        val stab = booleanPreferencesKey("stab")
        val stabMode = stringPreferencesKey("stab_mode")
        val ultraStab = booleanPreferencesKey("ultra_stab")
        val softwareEis = booleanPreferencesKey("software_eis")
        val meter = booleanPreferencesKey("meter")
        val mirror = booleanPreferencesKey("mirror")
        val keepManual = booleanPreferencesKey("keep_manual")
        val dateTime = booleanPreferencesKey("datetime")
        val grid = booleanPreferencesKey("grid")
        val cross = booleanPreferencesKey("cross")
        val level = booleanPreferencesKey("level")
        val framing = booleanPreferencesKey("framing")
        val horizon = booleanPreferencesKey("horizon")
        val zoomLock = booleanPreferencesKey("zoom_lock")
        val rotationOffset = intPreferencesKey("rotation_offset")
        val timelapse = intPreferencesKey("timelapse")
        val countdown = intPreferencesKey("countdown")
        val theme = stringPreferencesKey("theme")
        val prompterText = stringPreferencesKey("prompter_text")
        val prompterSpeed = floatPreferencesKey("prompter_speed")
        val project = stringPreferencesKey("project")
        val portraitRes = stringPreferencesKey("portrait_res")
        val landscapeRes = stringPreferencesKey("landscape_res")
        val fps = intPreferencesKey("fps")
        val lensMode = stringPreferencesKey("lens_mode")
        val facingFront = booleanPreferencesKey("facing_front")
        val manualEv = floatPreferencesKey("manual_ev")
        val manualTemp = intPreferencesKey("manual_temp")
        val manualTint = intPreferencesKey("manual_tint")
        val manualIso = intPreferencesKey("manual_iso")
        val manualShutter = stringPreferencesKey("manual_shutter")
        val manualBlur = floatPreferencesKey("manual_blur")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { decode(it) }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        // Read current via a single edit pass; DataStore edit gives us the live preferences.
        context.settingsStore.edit { p ->
            val current = decode(p)
            val next = transform(current)
            p[Keys.autoReview] = next.autoShowReview
            p[Keys.gallery] = next.saveToGallery
            p[Keys.stabMode] = next.stabilizationMode.name
            p[Keys.stab] = next.stabilizationMode.stabilization
            p[Keys.ultraStab] = next.ultraStabilization
            p[Keys.softwareEis] = next.softwareEis
            p[Keys.meter] = next.audioMeter
            p[Keys.mirror] = next.mirrorFront
            p[Keys.keepManual] = next.keepManualControls
            p[Keys.dateTime] = next.dateTimeInFilenames
            p[Keys.grid] = next.overlayGrid
            p[Keys.cross] = next.overlayCrosshair
            p[Keys.level] = next.overlayLevel
            p[Keys.framing] = next.overlayFraming
            p[Keys.horizon] = next.stabilizationMode.leveling
            p[Keys.zoomLock] = next.zoomLock
            p[Keys.rotationOffset] = next.rotationOffset
            p[Keys.timelapse] = next.timelapseSpeed
            p[Keys.countdown] = next.countdownSeconds
            p[Keys.theme] = next.theme
            p[Keys.prompterText] = next.teleprompterText
            p[Keys.prompterSpeed] = next.teleprompterSpeed
            p[Keys.project] = next.currentProject
            p[Keys.portraitRes] = next.portraitRes.name
            p[Keys.landscapeRes] = next.landscapeRes?.name ?: "OFF"
            p[Keys.fps] = next.fps
            p[Keys.lensMode] = next.lensMode.name
            p[Keys.facingFront] = next.facingFront
            p[Keys.manualEv] = next.savedManual.ev
            p[Keys.manualTemp] = next.savedManual.tempK
            p[Keys.manualTint] = next.savedManual.tint
            p[Keys.manualIso] = next.savedManual.iso ?: 0
            p[Keys.manualShutter] = (next.savedManual.shutterNs ?: 0L).toString()
            p[Keys.manualBlur] = next.savedManual.blur
        }
    }

    private fun decode(p: androidx.datastore.preferences.core.Preferences): AppSettings {
        // Stabilization mode is the source of truth. Migrate from the legacy booleans on first read after
        // upgrade (old horizonLock was small-angle leveling -> STANDARD, preserving familiar framing).
        val stabMode = p[Keys.stabMode]?.let { StabilizationMode.fromName(it) }
            ?: StabilizationMode.fromLegacy(p[Keys.stab] ?: true, p[Keys.horizon] ?: true)
        return AppSettings(
            autoShowReview = p[Keys.autoReview] ?: true,
            saveToGallery = p[Keys.gallery] ?: true,
            stabilizationMode = stabMode,
            stabilization = stabMode.stabilization,
            ultraStabilization = p[Keys.ultraStab] ?: false,
            softwareEis = p[Keys.softwareEis] ?: false,
            audioMeter = p[Keys.meter] ?: true,
            mirrorFront = p[Keys.mirror] ?: true,
            keepManualControls = p[Keys.keepManual] ?: false,
            dateTimeInFilenames = p[Keys.dateTime] ?: true,
            overlayGrid = p[Keys.grid] ?: false,
            overlayCrosshair = p[Keys.cross] ?: false,
            overlayLevel = p[Keys.level] ?: true,
            overlayFraming = p[Keys.framing] ?: true,
            horizonLock = stabMode.leveling,
            zoomLock = p[Keys.zoomLock] ?: false,
            rotationOffset = p[Keys.rotationOffset] ?: 0,
            timelapseSpeed = p[Keys.timelapse] ?: 30,
            countdownSeconds = p[Keys.countdown] ?: 0,
            theme = p[Keys.theme] ?: "system",
            teleprompterText = p[Keys.prompterText] ?: "",
            teleprompterSpeed = p[Keys.prompterSpeed] ?: 1f,
            currentProject = p[Keys.project] ?: "My Project",
            portraitRes = runCatching { Resolution.valueOf(p[Keys.portraitRes] ?: "HD") }.getOrDefault(Resolution.HD),
            landscapeRes = when (val raw = p[Keys.landscapeRes]) {
                null -> Resolution.HD                    // key absent: first-run default
                "OFF" -> null                            // user disabled the landscape file
                else -> runCatching { Resolution.valueOf(raw) }.getOrDefault(Resolution.HD)
            },
            fps = p[Keys.fps] ?: 30,
            lensMode = runCatching { LensMode.valueOf(p[Keys.lensMode] ?: "SINGLE") }.getOrDefault(LensMode.SINGLE),
            facingFront = p[Keys.facingFront] ?: false,
            savedManual = ManualState(
                ev = p[Keys.manualEv] ?: 0f,
                tempK = p[Keys.manualTemp] ?: 6500,
                tint = p[Keys.manualTint] ?: 0,
                iso = p[Keys.manualIso]?.takeIf { it > 0 },
                shutterNs = p[Keys.manualShutter]?.toLongOrNull()?.takeIf { it > 0 },
                blur = p[Keys.manualBlur] ?: 0f,
            ),
        )
    }
}
