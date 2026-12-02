package com.twintake.camera.ui.camera

import com.twintake.camera.data.AppSettings
import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.FormatCapabilities
import com.twintake.camera.domain.FormatRequest
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.PhotoResolution
import com.twintake.camera.domain.PhotoSettings
import com.twintake.camera.domain.PhotoSize
import com.twintake.camera.domain.ResolvedFormats
import com.twintake.camera.domain.ZoomRange
import com.twintake.camera.photo.PhotoFileRef
import com.twintake.camera.record.AudioLevel
import com.twintake.camera.record.RecorderState

/** Viewfinder layout: PiP (full-screen main + floating mini) or Split (two centered panels). */
enum class PreviewLayout {
    PIP, SPLIT;

    /** Reversible toggle (P4): PIP↔Split, indefinitely, in both camera modes. */
    fun toggled(): PreviewLayout = if (this == PIP) SPLIT else PIP
}

/** A playable reference to a recorded file (MediaStore uri or app-private path). */
data class MediaRef(val uri: String?, val path: String?)

/** A tap-to-focus point (normalized panel coords) + wall-clock time, for the transient focus ring. */
data class FocusTap(val x: Float, val y: Float, val atMs: Long)

data class ReviewPayload(val portrait: MediaRef, val landscape: MediaRef?, val project: String, val frontBack: Boolean = false)

/** One photo take: the P+L crops of a single frame (either may be null when disabled), plus optional RAW. */
data class PhotoReviewPayload(
    val portrait: PhotoFileRef?,
    val landscape: PhotoFileRef?,
    val raw: PhotoFileRef?,
    val project: String,
    val takeNumber: Int,
)

/** PHOTO-mode UI sub-state. Kept separate from the video fields so the two modes never cross-reset. */
data class PhotoUiState(
    val settings: PhotoSettings = PhotoSettings(),
    val capturing: Boolean = false,
    val saving: Boolean = false,
    val photoError: String? = null,
    val photoNotes: List<String> = emptyList(),
    val resolutionChoices: List<Pair<PhotoResolution, PhotoSize>> = emptyList(),
    val disabledOptions: Map<String, String> = emptyMap(),
    val formatOptions: List<com.twintake.camera.domain.PhotoFormatOption> = emptyList(),
    val rawAvailable: Boolean = false,
    val settingsOpen: Boolean = false,
    val lastPhoto: PhotoReviewPayload? = null,
    val reviewPayload: PhotoReviewPayload? = null,
)

data class CameraUiState(
    val settings: AppSettings = AppSettings(),
    /** PHOTO or VIDEO. Persisted (photo prefs lastMode); the shutter and controls branch on this. */
    val mode: CaptureMode = CaptureMode.VIDEO,
    val photo: PhotoUiState = PhotoUiState(),
    val capsReady: Boolean = false,
    val hasPermission: Boolean = false,
    val cameraError: String? = null,
    val formatCaps: FormatCapabilities = FormatCapabilities(),
    val request: FormatRequest = FormatRequest(),
    val resolved: ResolvedFormats = ResolvedFormats(com.twintake.camera.domain.Resolution.HD, com.twintake.camera.domain.Resolution.HD, 30, LensMode.SINGLE, emptyList()),
    val disabledOptions: Map<String, String> = emptyMap(),
    val formatNotes: List<String> = emptyList(),
    val lensMode: LensMode = LensMode.SINGLE,
    val layout: PreviewLayout = PreviewLayout.PIP,
    val facingFront: Boolean = false,
    val zoom: Float = 1f,
    val zoomRange: ZoomRange = ZoomRange(1f, 100f),
    val zoomPresets: List<Float> = listOf(1f, 2f, 5f, 10f, 30f, 100f),
    val showPipTracker: Boolean = false,
    val manual: ManualState = ManualState(),
    val manualSensorSupported: Boolean = true,
    val manualWbSupported: Boolean = true,
    val manualFocusSupported: Boolean = false,
    val isoMin: Int = 100,
    val isoMax: Int = 3200,
    val shutterMinNs: Long = 1_000L,
    val shutterMaxNs: Long = 1_000_000_000L,
    val recorderState: RecorderState = RecorderState.IDLE,
    val elapsedSeconds: Long = 0,
    val audioLevel: AudioLevel = AudioLevel(0f, 0f, false),
    val countdown: Int? = null,
    val timelapseMode: Boolean = false,
    val teleprompterOn: Boolean = false,
    val torchOn: Boolean = false,
    val aeAfLock: Boolean = false,
    val focusTap: FocusTap? = null,
    val project: String = "My Project",
    val projects: List<String> = listOf("My Project"),
    val storageLabel: String = "",
    val thermalBanner: String? = null,
    val levelRollDeg: Float = 0f,
    val levelValid: Boolean = true,
    // Resizable PiP mini (P8): scale multiplier + drag offset, persisted across mode/orientation.
    val pipScale: Float = 1f,
    val pipOffsetX: Float = 0f,
    val pipOffsetY: Float = 0f,
    // Independent Front/Back preview aspect assignment (P9); preview-only, recording unchanged.
    val frontBackAspect: com.twintake.camera.domain.FrontBackAspect = com.twintake.camera.domain.FrontBackAspect.BOTH_PORTRAIT,
    // Zoom guide map (P2, Iter16): intentional crop pan (upright normalized), expanded size, and drag
    // offset. Pan moves the real digital crop (WYSIWYG); position/size persist across orientation.
    val guidePanX: Float = 0f,
    val guidePanY: Float = 0f,
    val guideExpanded: Boolean = false,
    val guideOffsetX: Float = 0f,
    val guideOffsetY: Float = 0f,
    // Upright full-feed aspect (w/h) used to size the guide-map window so the overview shows the whole
    // wide scene and tap->pan maps exactly. Updated on orientation/camera change (P2).
    val guideMapAspect: Float = 0.75f,
    // Photographic Styles (Iteration 17): preset + 2D pad + undertone; resolved to a GL grade.
    val stylePresetId: String = "standard",
    val stylePadX: Float = 0f,
    val stylePadY: Float = 0f,
    val styleUndertone: Float = 0f,
    val stylesOpen: Boolean = false,
    val quarterTurns: Int = 0,
    val sensorW: Int = 1920,
    val sensorH: Int = 1440,
    val reviewPayload: ReviewPayload? = null,
    val lastTake: ReviewPayload? = null,
    val formatDrawerOpen: Boolean = false,
    val manualDrawerOpen: Boolean = false,
    val projectSheetOpen: Boolean = false,
    val teleprompterSheetOpen: Boolean = false,
) {
    val isRecording: Boolean get() = recorderState == RecorderState.RECORDING || recorderState == RecorderState.PAUSED
    val isPaused: Boolean get() = recorderState == RecorderState.PAUSED

    /**
     * The camera actually in use for the CURRENT mode (P2). PHOTO always uses a single lens at its own
     * persisted facing; VIDEO uses its own facing/lens mode. This keeps Video Front/Back from leaking
     * its front primary into Photo, and is the single source of truth for preview/capture routing.
     */
    val activeFacingFront: Boolean get() = if (mode == CaptureMode.PHOTO) photo.settings.photoFacingFront else facingFront
    val activeFrontBack: Boolean get() = mode == CaptureMode.VIDEO && lensMode == LensMode.FRONT_BACK
}
