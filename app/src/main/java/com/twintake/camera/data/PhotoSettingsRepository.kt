package com.twintake.camera.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.EnhanceMode
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.PhotoAspects
import com.twintake.camera.domain.PhotoFlash
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoResolution
import com.twintake.camera.domain.PhotoSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Separate DataStore file from the video settings ("twintake_settings") so photo and video preferences
// never cross-reset each other.
private val Context.photoStore by preferencesDataStore(name = "twintake_photo")

/** Persisted PHOTO preferences (independent of the video AppSettings). */
class PhotoSettingsRepository(private val context: Context) {

    private object Keys {
        val lastMode = stringPreferencesKey("last_mode")
        val photoFacingFront = booleanPreferencesKey("photo_facing_front")
        val aspects = stringPreferencesKey("aspects")
        val resolution = stringPreferencesKey("resolution")
        val format = stringPreferencesKey("format")
        val raw = booleanPreferencesKey("raw")
        val flash = stringPreferencesKey("flash")
        val timer = intPreferencesKey("timer")
        val grid = booleanPreferencesKey("grid")
        val gallery = booleanPreferencesKey("gallery")
        val keepOriginal = booleanPreferencesKey("keep_original")
        val enhance = stringPreferencesKey("enhance")
        val manualEv = floatPreferencesKey("manual_ev")
        val manualTemp = intPreferencesKey("manual_temp")
        val manualTint = intPreferencesKey("manual_tint")
        val manualIso = intPreferencesKey("manual_iso")
        val manualShutter = stringPreferencesKey("manual_shutter")
        val manualBlur = floatPreferencesKey("manual_blur")
        val manualFocusMf = booleanPreferencesKey("manual_focus_mf")
        val manualFocusProgress = floatPreferencesKey("manual_focus_progress")
        val stylePreset = stringPreferencesKey("style_preset")
        val stylePadX = floatPreferencesKey("style_pad_x")
        val stylePadY = floatPreferencesKey("style_pad_y")
        val styleUndertone = floatPreferencesKey("style_undertone")
    }

    val settings: Flow<PhotoSettings> = context.photoStore.data.map { decode(it) }

    suspend fun update(transform: (PhotoSettings) -> PhotoSettings) {
        context.photoStore.edit { p ->
            val next = transform(decode(p))
            p[Keys.lastMode] = next.lastMode.name
            p[Keys.photoFacingFront] = next.photoFacingFront
            p[Keys.aspects] = next.aspects.name
            p[Keys.resolution] = next.resolution.name
            p[Keys.format] = next.format.name
            p[Keys.raw] = next.rawEnabled
            p[Keys.flash] = next.flash.name
            p[Keys.timer] = next.timerSeconds
            p[Keys.grid] = next.grid
            p[Keys.gallery] = next.saveToGallery
            p[Keys.keepOriginal] = next.keepOriginal
            p[Keys.enhance] = next.enhance.name
            p[Keys.manualEv] = next.manual.ev
            p[Keys.manualTemp] = next.manual.tempK
            p[Keys.manualTint] = next.manual.tint
            p[Keys.manualIso] = next.manual.iso ?: 0
            p[Keys.manualShutter] = (next.manual.shutterNs ?: 0L).toString()
            p[Keys.manualBlur] = next.manual.blur
            p[Keys.manualFocusMf] = next.manual.focusMf
            p[Keys.manualFocusProgress] = next.manual.focusProgress
            p[Keys.stylePreset] = next.stylePresetId
            p[Keys.stylePadX] = next.stylePadX
            p[Keys.stylePadY] = next.stylePadY
            p[Keys.styleUndertone] = next.styleUndertone
        }
    }

    private fun decode(p: androidx.datastore.preferences.core.Preferences): PhotoSettings = PhotoSettings(
        lastMode = enumOr(p[Keys.lastMode], CaptureMode.VIDEO),
        photoFacingFront = p[Keys.photoFacingFront] ?: false,
        aspects = enumOr(p[Keys.aspects], PhotoAspects.BOTH),
        resolution = enumOr(p[Keys.resolution], PhotoResolution.MAX),
        format = enumOr(p[Keys.format], PhotoFormat.JPEG),
        rawEnabled = p[Keys.raw] ?: false,
        flash = enumOr(p[Keys.flash], PhotoFlash.OFF),
        timerSeconds = (p[Keys.timer] ?: 0).let { if (it in PhotoSettings.TIMER_OPTIONS) it else 0 },
        grid = p[Keys.grid] ?: false,
        saveToGallery = p[Keys.gallery] ?: true,
        keepOriginal = p[Keys.keepOriginal] ?: true,
        enhance = EnhanceMode.fromName(p[Keys.enhance]),
        manual = ManualState(
            ev = p[Keys.manualEv] ?: 0f,
            tempK = p[Keys.manualTemp] ?: 6500,
            tint = p[Keys.manualTint] ?: 0,
            iso = p[Keys.manualIso]?.takeIf { it > 0 },
            shutterNs = p[Keys.manualShutter]?.toLongOrNull()?.takeIf { it > 0 },
            blur = p[Keys.manualBlur] ?: 0f,
            focusMf = p[Keys.manualFocusMf] ?: false,
            focusProgress = p[Keys.manualFocusProgress] ?: 1f,
        ),
        stylePresetId = p[Keys.stylePreset] ?: "standard",
        stylePadX = p[Keys.stylePadX] ?: 0f,
        stylePadY = p[Keys.stylePadY] ?: 0f,
        styleUndertone = p[Keys.styleUndertone] ?: 0f,
    )

    private inline fun <reified T : Enum<T>> enumOr(raw: String?, default: T): T =
        if (raw == null) default else runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}
