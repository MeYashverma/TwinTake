package com.twintake.camera.domain

/** Top-level camera mode. Persisted so the app reopens in the last-used mode. */
enum class CaptureMode { PHOTO, VIDEO }

/**
 * Which aspect outputs a photo shutter produces. BOTH is the signature feature: one full-resolution
 * sensor frame yields an upright 9:16 portrait AND an upright 16:9 landscape, each an independent crop
 * of the same frame (never a crop of the other). Each output can be disabled independently.
 */
enum class PhotoAspects(val label: String) {
    BOTH("Both"),
    PORTRAIT_ONLY("9:16"),
    LANDSCAPE_ONLY("16:9");

    val portrait: Boolean get() = this != LANDSCAPE_ONLY
    val landscape: Boolean get() = this != PORTRAIT_ONLY
}

/** Photo file format. JPEG is always available; HEIC / Ultra HDR only when the device advertises them. */
enum class PhotoFormat(val label: String, val ext: String) {
    JPEG("JPEG", "jpg"),
    HEIC("HEIC", "heic"),
    ULTRA_HDR("Ultra HDR", "jpg");   // JPEG_R: SDR JPEG + embedded gain map, still a .jpg container
}

/** Flash behavior for a still capture. */
enum class PhotoFlash(val label: String) { OFF("Off"), ON("On"), AUTO("Auto") }

/**
 * A selectable photo resolution tier. The actual pixel dimensions always come from the probed JPEG
 * output sizes (see [PhotoFormatSelection]); this is the user's intent. The resolver maps it to a real
 * advertised size and never invents a dimension or upscales.
 */
enum class PhotoResolution(val label: String) {
    MAX("Max"),
    MP12("12 MP"),
    MP8("8 MP"),
    UHD4K("4K");
}

/**
 * Persisted PHOTO preferences, kept in a separate DataStore from the video [AppSettings] so changing a
 * photo preference never resets a video preference and vice versa. Defaults are independent of video.
 * The app ships opening in VIDEO (its existing identity); [lastMode] restores the user's last choice.
 */
data class PhotoSettings(
    val lastMode: CaptureMode = CaptureMode.VIDEO,
    /** Photo's OWN camera facing, independent of video facing/lens mode (P2). Defaults to rear. */
    val photoFacingFront: Boolean = false,
    val aspects: PhotoAspects = PhotoAspects.BOTH,
    val resolution: PhotoResolution = PhotoResolution.MAX,
    val format: PhotoFormat = PhotoFormat.JPEG,
    val rawEnabled: Boolean = false,
    val flash: PhotoFlash = PhotoFlash.OFF,
    val timerSeconds: Int = 0,
    val grid: Boolean = false,
    val saveToGallery: Boolean = true,
    /** Keep the un-graded capture alongside a styled output so the original is never lost. */
    val keepOriginal: Boolean = true,
    /** Multi-frame enhancement (Off/Auto/Enhanced). Off by default to preserve single-frame behavior. */
    val enhance: EnhanceMode = EnhanceMode.OFF,
    // Photo manual controls (separate persistence from the video ManualState).
    val manual: ManualState = ManualState(),
    // Photo Photographic Style (separate from the video style).
    val stylePresetId: String = "standard",
    val stylePadX: Float = 0f,
    val stylePadY: Float = 0f,
    val styleUndertone: Float = 0f,
) {
    val style: StyleGrade get() = PhotographicStyle.resolve(stylePresetId, stylePadX, stylePadY, styleUndertone)

    companion object {
        val TIMER_OPTIONS = listOf(0, 3, 5, 10)
    }
}
