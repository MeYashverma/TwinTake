package com.twintake.camera.ui.camera

import android.app.Application
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.OrientationEventListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.twintake.camera.TwinTakeApp
import com.twintake.camera.camera.CameraEngine
import com.twintake.camera.camera.CapabilityProbe
import com.twintake.camera.camera.DeviceCapabilities
import com.twintake.camera.camera.GyroStabilizer
import com.twintake.camera.camera.ThermalMonitor
import com.twintake.camera.domain.Bitrates
import com.twintake.camera.domain.CameraSelection
import com.twintake.camera.domain.CameraTarget
import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.HardwareZoomThrottle
import com.twintake.camera.domain.ZoomInterp
import com.twintake.camera.domain.CropGeometry
import com.twintake.camera.domain.EisMath
import com.twintake.camera.domain.FormatRequest
import com.twintake.camera.domain.FormatSelection
import com.twintake.camera.domain.GuideMap
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.PhotoAspects
import com.twintake.camera.domain.PhotoFlash
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoFormatSelection
import com.twintake.camera.domain.PhotoOutputPlanner
import com.twintake.camera.domain.PhotoResolution
import com.twintake.camera.domain.PhotoSettings
import com.twintake.camera.domain.PhotographicStyle
import com.twintake.camera.domain.Resolution
import com.twintake.camera.domain.TimeFormat
import com.twintake.camera.domain.ZoomModel
import com.twintake.camera.domain.ZoomRange
import com.twintake.camera.gl.RenderParams
import com.twintake.camera.gl.RenderThread
import com.twintake.camera.photo.PhotoCaptureEngine
import com.twintake.camera.photo.PhotoCaptureResult
import com.twintake.camera.photo.PhotoConfig
import com.twintake.camera.record.AudioLevel
import com.twintake.camera.record.DualRecorder
import com.twintake.camera.record.RecorderState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class CameraViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as TwinTakeApp).container
    private val settingsRepo = container.settings
    private val projectsRepo = container.projects
    private val takesRepo = container.takes
    private val photoSettingsRepo = container.photoSettings
    private val photosRepo = container.photos
    private val photoEngine = PhotoCaptureEngine(app, photosRepo)
    private var photoCountdownJob: Job? = null
    private var photoModeConfigured = false
    private var lastModeRestored = false

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    private var caps: DeviceCapabilities? = null
    private val render = RenderThread()
    private lateinit var engine: CameraEngine
    private lateinit var gyro: GyroStabilizer
    private lateinit var thermal: ThermalMonitor
    private var recorder: DualRecorder? = null
    private var orientationListener: OrientationEventListener? = null

    // Orientation (Iteration 24, fixed): the PREVIEW is drawn on a screen that now rotates with the
    // device (fullSensor), so the authoritative "upright on screen" reference is the DISPLAY rotation —
    // the canonical Camera2 preview source. The gravity accelerometer (quarterTurns) is kept as a
    // fallback, but it can lag, sit in the hysteresis band, or stall, which mis-rotated the preview
    // relative to the screen. We use ONE rotation source (display turns) — never display + gravity added
    // (that would double-rotate). displayTurns == Surface.ROTATION_0..3 == the gravity bucket when the UI
    // follows the device, so portrait is unchanged and landscape is correct in BOTH directions.
    @Volatile private var displayTurns = 0
    private var displayListener: DisplayManager.DisplayListener? = null

    /** Read the current display rotation as quarter turns (0..3). This is the screen's actual orientation. */
    private fun readDisplayTurns(): Int {
        val dm = getApplication<Application>().getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return displayTurns
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return displayTurns
        return display.rotation   // Surface.ROTATION_0 / 90 / 180 / 270 -> 0 / 1 / 2 / 3
    }

    private fun setupDisplayRotation() {
        displayTurns = readDisplayTurns()
        val dm = getApplication<Application>().getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    val t = readDisplayTurns()
                    if (t != displayTurns) {
                        android.util.Log.i("TwinTakeOrient", "display rotation -> $t (${t * 90} deg); gravity=${_state.value.quarterTurns}")
                        displayTurns = t
                    }
                }
            }
        }
        displayListener = listener
        dm.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
    }

    private var tickerJob: Job? = null
    private var countdownJob: Job? = null
    private var targetZoom = 1f
    private var displayZoom = 1f
    private var lastHardwareZoom = -1f
    // P3: rate-limit hardware-zoom repeating-request updates; P2: track the currently open camera config.
    private val hardwareZoomThrottle = HardwareZoomThrottle()
    private var openTarget = CameraTarget(LensMode.SINGLE, facingFront = false)
    private var lastTickMs = 0L
    // Render-side low-pass of the gyro warp to remove frame-to-frame jitter (smooth, steady pans).
    private var smoothWarpDx = 0f
    private var smoothWarpDy = 0f
    private var smoothWarpRoll = 0f
    @Volatile private var lastLevelPush = 0L
    private var streamW = 1920
    private var streamH = 1440
    private var started = false
    private var pendingReview: ReviewPayload? = null
    private var thermalGraceUntilMs = 0L
    @Volatile private var appInForeground = true
    @Volatile private var closedByPause = false

    init {
        viewModelScope.launch {
            settingsRepo.settings.collect { s ->
                _state.update { it.copy(settings = s, project = s.currentProject) }
                if (!started) return@collect
                // Keep the live request in sync with persisted format choices.
                applyRequest(FormatRequest(s.portraitRes, s.landscapeRes, s.fps, s.lensMode), reopen = false)
            }
        }
        viewModelScope.launch {
            projectsRepo.projects.collect { list -> _state.update { it.copy(projects = list) } }
        }
        viewModelScope.launch {
            photoSettingsRepo.settings.collect { ps ->
                _state.update { it.copy(photo = it.photo.copy(settings = ps)) }
                // Restore the last-used mode once, after capabilities are ready.
                if (!lastModeRestored && _state.value.capsReady) {
                    lastModeRestored = true
                    if (ps.lastMode == CaptureMode.PHOTO) setMode(CaptureMode.PHOTO)
                }
                refreshPhotoOptions()
            }
        }
        viewModelScope.launch { awaitCapabilities() }
    }

    private suspend fun awaitCapabilities() {
        var tries = 0
        while (caps == null && tries < 100) {
            caps = container.capabilities
            if (caps == null) { delay(50); tries++ }
        }
        val c = caps ?: run {
            _state.update { it.copy(cameraError = "Couldn't read camera capabilities") }
            return
        }
        val back = c.back
        val hwMin = back?.zoomMin ?: 1f
        val range = ZoomRange(hwMin, ZoomModel.MAX_ZOOM)
        _state.update {
            it.copy(
                capsReady = true,
                formatCaps = c.format,
                disabledOptions = FormatSelection.disabledOptions(c.format),
                zoomRange = range,
                zoomPresets = ZoomModel.presetsFor(range),
                manualSensorSupported = back?.hasManualSensor ?: false,
                manualWbSupported = back?.hasManualPostProcessing ?: false,
                manualFocusSupported = back?.hasManualFocus ?: false,
                isoMin = back?.isoRange?.first ?: 100,
                isoMax = back?.isoRange?.last ?: 3200,
                shutterMinNs = back?.exposureRangeNs?.first ?: 1_000L,
                shutterMaxNs = back?.exposureRangeNs?.last ?: 1_000_000_000L,
            )
        }
        setupEngine(c)
        refreshPhotoOptions()
        if (!lastModeRestored) {
            lastModeRestored = true
            if (_state.value.photo.settings.lastMode == CaptureMode.PHOTO) setMode(CaptureMode.PHOTO)
        }
    }

    private fun setupEngine(c: DeviceCapabilities) {
        render.onError = { msg -> _state.update { it.copy(cameraError = msg) } }
        render.start()
        engine = CameraEngine(getApplication(), c, render)
        engine.onError = { msg -> _state.update { it.copy(cameraError = msg) } }
        // After every (re)open, restore the photo session if we're in PHOTO mode (flip/resume/launch).
        engine.onOpened = {
            viewModelScope.launch {
                if (_state.value.mode == CaptureMode.PHOTO) {
                    engine.setManual(_state.value.photo.settings.manual)
                    reconfigurePhotoSession()
                }
            }
        }
        engine.start()
        gyro = GyroStabilizer(getApplication())
        thermal = ThermalMonitor(getApplication())
        thermal.onStatus = { status -> onThermal(status) }
        // Never nag on a cold launch: suppress the banner for the first few seconds (safety still acts).
        thermalGraceUntilMs = System.currentTimeMillis() + 8_000
        thermal.start(Executors.newSingleThreadExecutor())
        setupOrientation()
        setupDisplayRotation()
        started = true
        val s = _state.value.settings
        if (s.keepManualControls) _state.update { it.copy(manual = s.savedManual) }
        applyRequest(FormatRequest(s.portraitRes, s.landscapeRes, s.fps, s.lensMode), reopen = false)
        if (_state.value.hasPermission) openCamera()
        startTicker()
        // P0-E: save a developer capability diagnostic once at startup (app-external files). Never in the
        // normal camera UI; also exposed live via the debug screen (cameraDiagnosticText).
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { CapabilityProbe.saveDiagnostic(getApplication(), CapabilityProbe.probeDiagnostics(getApplication())) }
        }
    }

    /** Developer capability diagnostic (P0-E), probed live for the debug screen. */
    fun cameraDiagnosticText(): String =
        runCatching { CapabilityProbe.probeDiagnostics(getApplication()).toText() }
            .getOrElse { "Diagnostic unavailable: ${it.message}" }

    private fun setupOrientation() {
        orientationListener = object : OrientationEventListener(getApplication()) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                // Hysteresis (Iteration 24 P2): keep the current upright until the device is clearly
                // (>=10 deg) into the next bucket, so noise near a 45 deg boundary never snaps the
                // preview/photo 90 deg back and forth. A deliberate rotation still switches promptly.
                val turns = com.twintake.camera.domain.Orientation.quarterTurnsStable(orientation, _state.value.quarterTurns)
                if (turns != _state.value.quarterTurns) _state.update { it.copy(quarterTurns = turns) }
            }
        }.also { if (it.canDetectOrientation()) it.enable() }
    }

    private var previewASurface: android.view.Surface? = null
    private var previewBSurface: android.view.Surface? = null
    private var previewCSurface: android.view.Surface? = null

    /** A = portrait/back crop, B = landscape (Single) or front (Front/Back). */
    fun setPreviewSurfaces(a: android.view.Surface?, b: android.view.Surface?) {
        previewASurface = a
        previewBSurface = b
        render.setPreviewSurfaces(a, b)
    }

    // Idempotent: a SurfaceView resize on layout toggle re-delivers the SAME Surface object; skip the
    // re-attach so the GL pipeline keeps running uninterrupted (zero black frames).
    fun attachPreviewA(surface: android.view.Surface?) {
        if (surface === previewASurface) return
        previewASurface = surface
        render.setPreviewSurfaces(previewASurface, previewBSurface)
    }

    fun attachPreviewB(surface: android.view.Surface?) {
        if (surface === previewBSurface) return
        previewBSurface = surface
        render.setPreviewSurfaces(previewASurface, previewBSurface)
    }

    /** Zoom guide-map window (P2, Iter16). Idempotent like A/B; separate from the PiP surfaces. */
    fun attachPreviewC(surface: android.view.Surface?) {
        if (surface === previewCSurface) return
        previewCSurface = surface
        render.setPreviewSurfaceC(surface)
    }

    /** Rounded-corner radii (px) for the mini (B) and guide map (C), so GL content rounding matches the
     *  Compose border stroke. Called from the layout when sizes change (P3). */
    fun setOverlayRadii(miniPx: Float, mapPx: Float) = render.setOverlayRadii(miniPx, mapPx)

    /**
     * Tap on the overview to move the digital crop center (P2). [fx]/[fy] are window-normalized
     * (y-down, 0..1). The map window is sized to the upright full-feed aspect, so the overview's
     * cover-fit is a no-op (uvScale 1,1) and the tap maps LINEARLY to an upright-space pan offset:
     * panX = fx-0.5, panY = 0.5-fy (y-up). Clamped to the pan room at the current zoom, then animated.
     * WYSIWYG: the same pan drives the recorded crop. Back-camera only (no mirror), so no flip needed.
     */
    fun tapGuideMap(fx: Float, fy: Float) {
        val zoom = _state.value.zoom
        val targetX = com.twintake.camera.domain.GuideMap.clampPan(fx - 0.5f, zoom)
        val targetY = com.twintake.camera.domain.GuideMap.clampPan(0.5f - fy, zoom)
        animatePan(targetX, targetY)
    }

    /**
     * Drag inside the guide map to pan the real digital crop toward the finger (P1). Direct (no animation)
     * so it tracks the finger continuously; clamped to the pan room at the current zoom. WYSIWYG — the
     * same pan drives the recorded/captured crop. Back-camera only (no mirror).
     */
    fun dragGuidePan(fx: Float, fy: Float) {
        panJob?.cancel()
        val zoom = _state.value.zoom
        val tx = com.twintake.camera.domain.GuideMap.clampPan(fx - 0.5f, zoom)
        val ty = com.twintake.camera.domain.GuideMap.clampPan(0.5f - fy, zoom)
        _state.update { it.copy(guidePanX = tx, guidePanY = ty) }
    }

    /** Smoothly move the crop pan toward a target (flicker-free, no camera restart). */
    private fun animatePan(tx: Float, ty: Float) {
        panJob?.cancel()
        panJob = viewModelScope.launch {
            val steps = 12
            val sx = _state.value.guidePanX
            val sy = _state.value.guidePanY
            for (i in 1..steps) {
                val f = i.toFloat() / steps
                val ease = f * f * (3f - 2f * f)   // smoothstep
                _state.update { it.copy(guidePanX = sx + (tx - sx) * ease, guidePanY = sy + (ty - sy) * ease) }
                kotlinx.coroutines.delay(16)
            }
        }
    }
    private var panJob: kotlinx.coroutines.Job? = null

    /** Expand/collapse the guide map to a larger overview. */
    fun toggleGuideExpanded() { _state.update { it.copy(guideExpanded = !it.guideExpanded) } }

    /** Drag-reposition the guide map (clamped on-screen by the layout). */
    fun dragGuide(dx: Float, dy: Float) {
        _state.update { it.copy(guideOffsetX = it.guideOffsetX + dx, guideOffsetY = it.guideOffsetY + dy) }
    }

    /** Restore the map's default size + position + centered crop. */
    fun resetGuide() {
        panJob?.cancel()
        _state.update { it.copy(guideExpanded = false, guideOffsetX = 0f, guideOffsetY = 0f, guidePanX = 0f, guidePanY = 0f) }
    }

    // ---- Photographic Styles (Iteration 17) ----
    fun toggleStyles() { _state.update { it.copy(stylesOpen = !it.stylesOpen) } }
    fun setStylePreset(id: String) { _state.update { it.copy(stylePresetId = id) } }
    fun setStylePad(x: Float, y: Float) { _state.update { it.copy(stylePadX = x, stylePadY = y) } }
    fun setStyleUndertone(v: Float) { _state.update { it.copy(styleUndertone = v) } }

    /** Layout Switcher (and the PiP expand icon): PiP <-> Split, in both camera modes. */
    fun toggleLayout() {
        _state.update { it.copy(layout = it.layout.toggled()) }
    }

    /** Pinch-resize the PiP mini (aspect preserved, bounded). Persisted across mode/orientation. */
    fun resizePip(pinch: Float) {
        _state.update { it.copy(pipScale = com.twintake.camera.domain.PipMath.resized(it.pipScale, pinch)) }
    }

    /** Drag-reposition the PiP mini; the layout clamps it on-screen. */
    fun dragPip(dx: Float, dy: Float) {
        _state.update { it.copy(pipOffsetX = it.pipOffsetX + dx, pipOffsetY = it.pipOffsetY + dy) }
    }

    /** Restore the mini's default size + position. */
    fun resetPip() {
        _state.update { it.copy(pipScale = 1f, pipOffsetX = 0f, pipOffsetY = 0f) }
    }

    /** Cycle the Front/Back preview aspect assignment (P9). Preview-only; recording format unchanged. */
    fun cycleFrontBackAspect() {
        _state.update { it.copy(frontBackAspect = it.frontBackAspect.next()) }
    }

    fun setPermission(granted: Boolean) {
        _state.update { it.copy(hasPermission = granted) }
        if (granted && started && _state.value.recorderState == RecorderState.IDLE) openCamera()
    }

    // ---- Activity lifecycle: open on resume, close on pause, auto-recover after a drop ----

    fun onActivityResume() {
        appInForeground = true
        if (!started) return
        // Re-open only after a pause/close or a device drop — never during the initial open, which
        // setupEngine already started (probing session state here would race the first configuration).
        if (closedByPause || engine.needsReopen) {
            closedByPause = false
            if (_state.value.hasPermission && _state.value.recorderState == RecorderState.IDLE) {
                _state.update { it.copy(cameraError = null) }
                openCamera()
            }
        }
    }

    fun onActivityPause() {
        appInForeground = false
        if (!started) return
        if (_state.value.recorderState != RecorderState.IDLE) stopRecording()
        engine.close()
        gyro.stop()
        closedByPause = true
    }

    private fun openCamera() {
        // Hard gate: never open the camera or start the gyro pipeline without both runtime permissions.
        val app = getApplication<Application>()
        val ok = app.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!ok) return
        val c = caps ?: return
        val s = _state.value
        // Mode-aware camera selection (P2): PHOTO uses its own single-lens facing; VIDEO its own config.
        val target = CameraSelection.targetFor(s.mode, s.photo.settings.photoFacingFront, s.lensMode, s.facingFront)
        val lens = if (target.facingFront) c.front else c.back
        val need4k = s.resolved.portrait == Resolution.UHD4K || s.resolved.landscape == Resolution.UHD4K
        val size = com.twintake.camera.camera.CapabilityProbe.chooseStreamSize(lens ?: c.back!!, need4k, s.resolved.fps)
        streamW = size.width; streamH = size.height
        _state.update { it.copy(sensorW = size.width, sensorH = size.height) }
        engine.open(target.lensMode, target.facingFront, size, s.resolved.fps, s.settings.stabilization)
        openTarget = target
        hardwareZoomThrottle.reset()
        gyro.enabled = s.settings.stabilization
        gyro.horizonLock = s.settings.horizonLock
        gyro.fullHorizon = s.settings.stabilizationMode.fullHorizon
        gyro.zoomLock = s.settings.zoomLock
        gyro.start()
        refreshPhotoOptions()
    }

    // ---- Format / lens ----

    private fun applyRequest(request: FormatRequest, reopen: Boolean) {
        val c = caps ?: return
        val resolved = FormatSelection.resolve(request, c.format)
        _state.update {
            it.copy(request = request, resolved = resolved, formatNotes = resolved.notes, lensMode = resolved.lensMode)
        }
        if (reopen && !_state.value.isRecording) openCamera()
    }

    fun setPortraitRes(res: Resolution) = persistFormat { it.copy(portrait = res) }
    fun setLandscapeRes(res: Resolution?) = persistFormat { it.copy(landscape = res) }
    fun setFps(fps: Int) = persistFormat { it.copy(fps = fps) }
    fun setLensMode(mode: LensMode) = persistFormat { it.copy(lensMode = mode) }

    private fun persistFormat(transform: (FormatRequest) -> FormatRequest) {
        if (_state.value.isRecording) return
        val next = transform(_state.value.request)
        viewModelScope.launch {
            settingsRepo.update { it.copy(portraitRes = next.portrait, landscapeRes = next.landscape, fps = next.fps, lensMode = next.lensMode) }
        }
        applyRequest(next, reopen = true)
    }

    fun flipCamera() {
        val s = _state.value
        if (s.isRecording || s.photo.capturing) return
        if (s.mode == CaptureMode.PHOTO) {
            // Photo has its OWN facing, independent of video. Reopen the single photo camera at it.
            val front = !s.photo.settings.photoFacingFront
            _state.update { it.copy(photo = it.photo.copy(settings = it.photo.settings.copy(photoFacingFront = front))) }
            viewModelScope.launch { photoSettingsRepo.update { it.copy(photoFacingFront = front) } }
            photoModeConfigured = false
            openCamera()
        } else {
            if (s.lensMode == LensMode.FRONT_BACK) return
            val front = !s.facingFront
            _state.update { it.copy(facingFront = front) }
            viewModelScope.launch { settingsRepo.update { it.copy(facingFront = front) } }
            openCamera()
        }
    }

    fun toggleFormatDrawer() = _state.update { it.copy(formatDrawerOpen = !it.formatDrawerOpen, manualDrawerOpen = false) }
    fun toggleManualDrawer() = _state.update { it.copy(manualDrawerOpen = !it.manualDrawerOpen, formatDrawerOpen = false) }
    fun toggleProjectSheet() = _state.update { it.copy(projectSheetOpen = !it.projectSheetOpen) }
    fun toggleTeleprompterSheet() = _state.update { it.copy(teleprompterSheetOpen = !it.teleprompterSheetOpen) }
    fun dismissFormatNotes() = _state.update { it.copy(formatNotes = emptyList()) }
    fun dismissError() = _state.update { it.copy(cameraError = null) }

    // ---- Zoom ----

    fun setZoomTarget(z: Float) { targetZoom = _state.value.zoomRange.clamp(z) }
    fun zoomPreset(z: Float) = setZoomTarget(z)
    fun pinchZoom(factor: Float) = setZoomTarget(targetZoom * factor)


    // ---- Manual controls ----

    fun updateManual(transform: (ManualState) -> ManualState) {
        val next = transform(_state.value.manual)
        _state.update { it.copy(manual = next) }
        if (::engine.isInitialized) engine.setManual(next)
        if (_state.value.settings.keepManualControls) {
            viewModelScope.launch { settingsRepo.update { it.copy(savedManual = next) } }
        }
    }

    fun resetManual() {
        _state.update { it.copy(manual = ManualState()) }
        if (::engine.isInitialized) engine.setManual(ManualState())
        viewModelScope.launch { settingsRepo.update { it.copy(savedManual = ManualState()) } }
    }

    fun toggleTorch() {
        val on = !_state.value.torchOn
        _state.update { it.copy(torchOn = on) }
        if (::engine.isInitialized) engine.setTorch(on)
    }

    fun toggleTeleprompter() = _state.update { it.copy(teleprompterOn = !it.teleprompterOn) }

    /** Top-bar button: turn off if showing; otherwise show the script, or open the editor if empty. */
    fun onTeleprompterButton() {
        val s = _state.value
        when {
            s.teleprompterOn -> _state.update { it.copy(teleprompterOn = false) }
            s.settings.teleprompterText.isBlank() -> _state.update { it.copy(teleprompterSheetOpen = true) }
            else -> _state.update { it.copy(teleprompterOn = true) }
        }
    }
    fun toggleTimelapse() = _state.update { it.copy(timelapseMode = !it.timelapseMode) }

    fun tapFocus(nx: Float, ny: Float) { if (::engine.isInitialized) engine.tapFocus(nx, ny) }

    /**
     * Map a tap on the primary preview window (normalized, y down) to sensor AF/AE coordinates using
     * the EXACT live sampler chain (digital zoom, EIS warp, roll, guard inset, cover clip + overscan,
     * and the shader's effective rotation). Previously this used the FILE crop and ignored zoom/warp,
     * so taps at high zoom or near the frame edges focused the wrong spot. [windowAspect] is the real
     * panel w/h so the cover-crop fraction is exact for any layout (PiP/Split/full-screen).
     */
    fun tapFocusPreview(nx: Float, ny: Float, windowAspect: Float) {
        _state.update { it.copy(focusTap = FocusTap(nx, ny, System.currentTimeMillis())) }
        val s = _state.value
        val primaryFront = s.activeFacingFront && !s.activeFrontBack
        // Front single-lens AF regions are not wired to the front session; keep its continuous AF.
        if (primaryFront) return
        val p = render.params
        val baked = render.backBakedRotation
        val shaderRot = com.twintake.camera.domain.Orientation.appliedRotation(p.rotationPortrait, baked, p.rotationOffset, p.sensorOrientation)
        val aspectRot = com.twintake.camera.domain.Orientation.aspectRotation(p.rotationPortrait, baked, p.rotationOffset)
        val guardInset = maxOf(p.eisInset, EisMath.EDGE_GUARD_INSET)
        val fullAspect = CropGeometry.screenAspect(CropGeometry.Rect(0f, 0f, 1f, 1f), p.sensorW, p.sensorH, aspectRot)
        val overscan = EisMath.coverOverscan(p.eisDx, p.eisDy, p.rollDeg, fullAspect, guardInset)
        val (sx, sy) = com.twintake.camera.domain.GuideMap.tapToSensor(
            nx, ny, p.sensorW, p.sensorH, shaderRot, aspectRot, p.glScale, guardInset,
            p.eisDx, p.eisDy, p.rollDeg, p.mirror, windowAspect, overscan,
        )
        tapFocus(sx, sy)
    }

    /** Tap on the full-screen viewfinder: nx/ny are normalized within the upright sensor viewport. */
    fun tapFocusFullScreen(nx: Float, ny: Float) {
        val s = _state.value
        val primaryFront = s.activeFacingFront && !s.activeFrontBack
        val sensorOrientation = (if (primaryFront) caps?.front?.sensorOrientation else caps?.back?.sensorOrientation) ?: 90
        // Display-referenced rotation (Iteration 24 fix): matches the preview the user tapped.
        val turns = if (displayTurns in 0..3) displayTurns else s.quarterTurns
        val rot = (CropGeometry.outputRotation(sensorOrientation, primaryFront, turns, 0) + s.settings.rotationOffset) % 360
        val sx: Float; val sy: Float
        when (rot) {
            90 -> { sx = ny; sy = 1f - nx }
            180 -> { sx = 1f - nx; sy = 1f - ny }
            270 -> { sx = 1f - ny; sy = nx }
            else -> { sx = nx; sy = ny }
        }
        tapFocus(sx, sy)   // full sensor, so normalized coords map directly
    }
    fun toggleAeAfLock() {
        val locked = !_state.value.aeAfLock
        _state.update { it.copy(aeAfLock = locked) }
        if (::engine.isInitialized) engine.setAeAfLock(locked)
    }

    fun selectProject(name: String) {
        _state.update { it.copy(project = name, projectSheetOpen = false) }
        viewModelScope.launch { settingsRepo.update { it.copy(currentProject = name) } }
    }

    fun createProject(name: String) {
        viewModelScope.launch {
            projectsRepo.create(name)
            selectProject(com.twintake.camera.domain.FileNaming.sanitizeProject(name))
        }
    }

    fun saveTeleprompter(text: String, speed: Float) {
        viewModelScope.launch { settingsRepo.update { it.copy(teleprompterText = text, teleprompterSpeed = speed) } }
        _state.update { it.copy(teleprompterSheetOpen = false, teleprompterOn = text.isNotBlank()) }
    }

    // ---- Recording ----

    fun onShutter() {
        val s = _state.value
        if (s.mode == CaptureMode.PHOTO) { onPhotoShutter(); return }
        when {
            s.isRecording -> stopRecording()
            s.countdown != null -> { countdownJob?.cancel(); _state.update { it.copy(countdown = null) } }
            s.settings.countdownSeconds > 0 -> startCountdown(s.settings.countdownSeconds)
            else -> startRecording()
        }
    }

    private fun startCountdown(seconds: Int) {
        countdownJob = viewModelScope.launch {
            for (i in seconds downTo 1) {
                _state.update { it.copy(countdown = i) }
                delay(1000)
            }
            _state.update { it.copy(countdown = null) }
            startRecording()
        }
    }

    fun onPauseResume() {
        val r = recorder ?: return
        if (_state.value.isPaused) { r.resume(); _state.update { it.copy(recorderState = RecorderState.RECORDING) } }
        else { r.pause(); _state.update { it.copy(recorderState = RecorderState.PAUSED) } }
    }

    private fun startRecording() {
        val s = _state.value
        // Block a new take while a previous one is still finalizing (STOPPING): otherwise the old stop
        // coroutine could null the NEW encoder surfaces / overwrite the recorder mid-finalize (rapid
        // start/stop race -> corrupted or empty file).
        if (!s.hasPermission || s.isRecording || s.recorderState == RecorderState.STOPPING) return
        // Heavy recording init (MediaStore insert, 2x MediaCodec 4K encoders + input surfaces, AudioRecord,
        // AAC encoder, MediaMuxer) runs OFF the main thread so pressing Record never freezes the camera UI.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val tPress = android.os.SystemClock.elapsedRealtime()
            val resolved = s.resolved
            val takeNumber = projectsRepo.nextTakeNumber(s.project)
            val speed = if (s.timelapseMode) s.settings.timelapseSpeed else 1
            try {
                val pHandle = takesRepo.createHandle(s.project, takeNumber, true, s.settings.saveToGallery, s.settings.dateTimeInFilenames)
                val lHandle = resolved.landscape?.let {
                    takesRepo.createHandle(s.project, takeNumber, false, s.settings.saveToGallery, s.settings.dateTimeInFilenames)
                }
                val rec = DualRecorder(
                    resolved.portrait, resolved.landscape, resolved.fps, caps?.supportsHevc ?: false,
                    pHandle.target, lHandle?.target, speed,
                    frontBack = resolved.lensMode == LensMode.FRONT_BACK,
                    realtimeClock = caps?.back?.timestampRealtime ?: false,
                )
                rec.onLevel = { level ->
                    // Audio levels arrive at capture rate; throttle the meter to ~10Hz so it doesn't
                    // recompose the HUD continuously during recording.
                    val now = System.currentTimeMillis()
                    if (now - lastLevelPush >= 100) { lastLevelPush = now; _state.update { it.copy(audioLevel = level) } }
                }
                rec.onError = { msg -> _state.update { it.copy(cameraError = msg) } }
                recorder = rec
                val tHandles = android.os.SystemClock.elapsedRealtime()
                // start() creates the encoders + their input surfaces; only then are they non-null.
                rec.start()
                val tEnc = android.os.SystemClock.elapsedRealtime()
                // Per-take GL frame-drop counters start fresh so the summary reports this take's drops.
                render.resetFrameStats()
                // Attach encoder windows + start the clock atomically on the GL thread so the shared
                // time origin anchors to the first frame actually encoded (P3 startup sync).
                render.beginRecording(rec, rec.portraitSurface, rec.landscapeSurface)
                _state.update { it.copy(recorderState = RecorderState.RECORDING, elapsedSeconds = 0, formatDrawerOpen = false, manualDrawerOpen = false) }
                // Stash handles for finalize.
                recordingHandles = listOfNotNull(pHandle, lHandle)
                // Lightweight startup instrumentation (logcat) to measure the real record-start bottleneck.
                android.util.Log.i("TwinTakeRec", "start ${resolved.portrait.label}/${resolved.landscape?.label ?: "off"}@${resolved.fps} " +
                    "handles=${tHandles - tPress}ms encoders+audio=${tEnc - tHandles}ms total=${android.os.SystemClock.elapsedRealtime() - tPress}ms")
            } catch (e: Exception) {
                _state.update { it.copy(cameraError = "Couldn't start recording: ${e.message}") }
            }
        }
    }

    private var recordingHandles: List<com.twintake.camera.data.RecordingHandle> = emptyList()

    private fun stopRecording() {
        val rec = recorder ?: return
        val handles = recordingHandles
        viewModelScope.launch {
            _state.update { it.copy(recorderState = RecorderState.STOPPING) }
            render.endRecording()
            // Report genuine GL capture drops for this take in the recorder's stop summary (P1).
            val (consumed, dropped) = render.frameStats()
            rec.glConsumedFrames = consumed; rec.glDroppedFrames = dropped
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { rec.stop() }
            for (h in handles) takesRepo.finalize(h, result.success)
            recorder = null
            recordingHandles = emptyList()
            lastFinishedHandles = if (result.success) handles else null
            _state.update { it.copy(recorderState = RecorderState.IDLE, audioLevel = AudioLevel(0f, 0f, false)) }
            if (result.success) emitReview()
            else _state.update { it.copy(cameraError = result.error ?: "Recording failed") }
        }
    }

    private fun emitReview() {
        val handles = lastFinishedHandles ?: return
        val portrait = handles.firstOrNull { it.portrait } ?: return
        val landscape = handles.firstOrNull { !it.portrait }
        val payload = ReviewPayload(
            portrait = MediaRef(portrait.uri?.toString(), portrait.path),
            landscape = landscape?.let { MediaRef(it.uri?.toString(), it.path) },
            project = _state.value.project,
            frontBack = _state.value.lensMode == LensMode.FRONT_BACK,
        )
        lastFinishedHandles = null
        _state.update {
            it.copy(lastTake = payload, reviewPayload = if (it.settings.autoShowReview) payload else null)
        }
    }

    private var lastFinishedHandles: List<com.twintake.camera.data.RecordingHandle>? = null

    fun consumeReview() = _state.update { it.copy(reviewPayload = null) }
    fun openLastReview() {
        val take = _state.value.lastTake ?: return
        _state.update { it.copy(reviewPayload = take) }
    }

    // ---- Thermal ----

    private fun onThermal(status: Int) {
        // Suppress the banner during the cold-launch grace window; safety fallbacks still apply.
        val inGrace = System.currentTimeMillis() < thermalGraceUntilMs
        val banner = if (inGrace) null else ThermalMonitor.message(status).ifEmpty { null }
        _state.update { it.copy(thermalBanner = banner) }
        if (ThermalMonitor.needsSafeStop(status) && _state.value.isRecording) {
            stopRecording()
        } else if (ThermalMonitor.needsFallback(status) && !_state.value.isRecording) {
            val req = _state.value.request
            if (req.fps > 30 || req.portrait == Resolution.UHD4K || req.landscape == Resolution.UHD4K) {
                persistFormat { it.copy(fps = minOf(it.fps, 30), portrait = Resolution.HD, landscape = it.landscape?.let { _ -> Resolution.HD }) }
            }
        }
    }

    // ---- Render ticker: zoom animation, EIS warp, storage, timer ----

    private fun startTicker() {
        tickerJob?.cancel()
        // Run the 60Hz render-param loop OFF the main thread so heavy per-frame work (crop math, warp,
        // RenderParams alloc) never competes with Compose during 4K recording. Only throttled, changed
        // values are pushed to the UI StateFlow below; render.params stays @Volatile at full rate.
        tickerJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            var storageTick = 0
            var displayPollTick = 0
            var lastZoomPushed = -1f
            var lastLevelPush = 0L
            var lastElapsed = -1L
            var lastMapAspect = -1f
            lastTickMs = System.currentTimeMillis()
            while (true) {
                // Idle while backgrounded (camera closed) to avoid wasted CPU / heat.
                if (!appInForeground) { delay(250); lastTickMs = System.currentTimeMillis(); continue }
                val s = _state.value
                val nowMs = System.currentTimeMillis()
                val dt = (nowMs - lastTickMs).coerceIn(1L, 100L) / 1000f
                lastTickMs = nowMs
                // P3: dt-aware render-zoom easing — identical feel at any loop rate (no timing jitter).
                displayZoom = ZoomInterp.step(displayZoom, targetZoom, dt)
                val c = caps
                val frontBack = s.activeFrontBack
                val primaryFront = s.activeFacingFront && !frontBack
                val lens = if (primaryFront) c?.front else c?.back
                val hwMin = lens?.zoomMin ?: 1f
                val hwMax = lens?.zoomMax ?: 1f
                // P1: the guide engages early (hysteresis). In the guide zone keep the SENSOR feed WIDE
                // (hardware at min) and carry zoom digitally in GL, so the same texture yields a genuine
                // live wide overview AND the zoomed primary. Total zoom is unchanged → framing continuous.
                val trackerOn = ZoomModel.guideActive(displayZoom, s.showPipTracker) && !frontBack
                val split = if (trackerOn) com.twintake.camera.domain.ZoomSplit(hwMin, (displayZoom / hwMin).coerceAtLeast(1f))
                    else ZoomModel.split(displayZoom, hwMin, hwMax)
                // P3: coalesced + rate-limited hardware zoom (no 60 Hz repeating-request flood).
                if (::engine.isInitialized && hardwareZoomThrottle.shouldPush(split.hardware, nowMs)) {
                    engine.setHardwareZoom(split.hardware)
                    lastHardwareZoom = split.hardware
                }
                val warp = if (::gyro.isInitialized) gyro.warp else com.twintake.camera.camera.EisWarp()
                gyro.totalZoom = displayZoom
                gyro.ultra = s.settings.ultraStabilization
                gyro.horizonLock = s.settings.horizonLock
                gyro.zoomLock = s.settings.zoomLock
                val fullHorizon = s.settings.stabilizationMode.fullHorizon
                gyro.fullHorizon = fullHorizon
                // Rely CLEANLY on the device's hardware OIS + video/preview EIS by default. The custom gyro
                // warp is applied only when the user opts in (softwareEis) OR the lens has no hardware
                // video/preview stabilization (fallback). This stops custom offsets from lagging the frames
                // or fighting hardware stab (the source of micro-jitter and roll-induced black corners).
                val hwEis = lens?.hasVideoEis == true || lens?.hasPreviewStabilization == true
                val useSoftwareEis = s.settings.stabilization && ::gyro.isInitialized && gyro.available &&
                    (s.settings.softwareEis || !hwEis)
                gyro.enabled = useSoftwareEis
                // Light render-side low-pass removes residual sensor-noise jitter; targets are zero when
                // hardware-only so the warp settles to nothing (rock-steady hardware preview).
                val wA = EisMath.alphaForDt(0.016f, EisMath.OUTPUT_SMOOTH_TAU)
                smoothWarpDx += ((if (useSoftwareEis) warp.dx else 0f) - smoothWarpDx) * wA
                smoothWarpDy += ((if (useSoftwareEis) warp.dy else 0f) - smoothWarpDy) * wA
                // Full Horizon Lock roll is applied even when hardware EIS handles translation (the roll is
                // independent of the translational warp), so it must NOT be gated on useSoftwareEis.
                smoothWarpRoll += ((if (fullHorizon || useSoftwareEis) warp.rollDeg else 0f) - smoothWarpRoll) * wA
                // Reserve crop headroom only when the software warp is actually applied.
                val eisInset = if (useSoftwareEis) EisMath.margin(s.settings.horizonLock, ZoomModel.zoomLockActive(displayZoom, s.settings.zoomLock)) else 0f
                // Display-referenced orientation (Iteration 24 fix): the screen rotates with the device, so
                // the DISPLAY rotation is the single authoritative source for "upright on screen". Using the
                // gravity accelerometer alone mis-rotated the preview when it lagged / sat in the hysteresis
                // band. displayTurns tracks the actual screen orientation (both landscape directions), so the
                // preview, encoders, level and horizon lock all stay upright. ONE source — never added to
                // gravity (that double-rotates). Falls back to the gravity bucket only if display is unreadable.
                // Safety net: re-read the display rotation ~2x/sec so the preview stays correct even if a
                // device ever drops a DisplayListener callback (the reported "rotation doesn't update" bug).
                if (displayPollTick++ % 30 == 0) displayTurns = readDisplayTurns()
                val turns = if (displayTurns in 0..3) displayTurns else s.quarterTurns
                gyro.quarterTurns = turns
                val sensorOrientation = lens?.sensorOrientation ?: 90
                val rot = CropGeometry.outputRotation(sensorOrientation, primaryFront, turns, 0)
                val frontRot = CropGeometry.outputRotation(c?.front?.sensorOrientation ?: 270, true, turns, 0)
                // Upright full-feed aspect for the guide-map window: sizing the overview to THIS aspect
                // makes its cover-fit a no-op (full wide scene shown) and the tap->pan mapping exact,
                // on every HAL (baked or not). Matches RenderThread.drawGuideMap's fullAspect.
                val mapAspect = CropGeometry.screenAspect(
                    CropGeometry.Rect(0f, 0f, 1f, 1f), streamW, streamH,
                    com.twintake.camera.domain.Orientation.aspectRotation(rot, render.backBakedRotation, s.settings.rotationOffset),
                )
                render.params = RenderParams(
                    sensorW = streamW, sensorH = streamH,
                    portraitCrop = CropGeometry.portraitCrop(streamW, streamH, turns),
                    landscapeCrop = CropGeometry.landscapeCrop(streamW, streamH, turns),
                    rotationPortrait = rot, rotationLandscape = rot,
                    sensorOrientation = sensorOrientation,
                    frontSensorOrientation = c?.front?.sensorOrientation ?: 270,
                    glScale = split.glCropScale,
                    eisDx = smoothWarpDx, eisDy = smoothWarpDy, eisInset = eisInset, rollDeg = smoothWarpRoll,
                    horizonLock = fullHorizon,
                    mirror = primaryFront && s.settings.mirrorFront,
                    blur = if (s.mode == CaptureMode.PHOTO) s.photo.settings.manual.blur else s.manual.blur,
                    sharpen = ZoomModel.outputSharpen(displayZoom),
                    landscapeEnabled = s.resolved.dualFile,
                    frontBackMode = frontBack,
                    frontMirror = s.settings.mirrorFront,
                    frontRotation = frontRot,
                    rotationOffset = s.settings.rotationOffset,
                    trackerActive = trackerOn,
                    fps = s.resolved.fps,
                    // Intentional crop pan only in the guide-map range; clamped to the room at this zoom
                    // so it auto-shrinks on zoom-out and resets to 0 on camera switch / below 15x.
                    panX = if (trackerOn) com.twintake.camera.domain.GuideMap.clampPan(s.guidePanX, displayZoom) else 0f,
                    panY = if (trackerOn) com.twintake.camera.domain.GuideMap.clampPan(s.guidePanY, displayZoom) else 0f,
                    style = if (s.mode == CaptureMode.PHOTO) s.photo.settings.style
                    else PhotographicStyle.resolve(s.stylePresetId, s.stylePadX, s.stylePadY, s.styleUndertone),
                )
                // Throttle UI recomposition: push zoom only while it actually changes (zoom animation),
                // the level at ~12Hz, and elapsed only when the second ticks. At idle this pushes almost
                // nothing, so the HUD/controls don't recompose at 60Hz (the 4K UI-lag fix).
                val now = System.currentTimeMillis()
                val tracker = ZoomModel.guideActive(displayZoom, s.showPipTracker)
                val elapsed = recorder?.elapsedSeconds()
                val zoomChanged = kotlin.math.abs(displayZoom - lastZoomPushed) > 0.005f
                val levelDue = now - lastLevelPush >= 80
                val elapsedChanged = elapsed != null && elapsed != lastElapsed
                val trackerChanged = tracker != s.showPipTracker
                val mapAspectChanged = kotlin.math.abs(mapAspect - lastMapAspect) > 0.001f
                if (zoomChanged || levelDue || elapsedChanged || trackerChanged || mapAspectChanged) {
                    _state.update {
                        it.copy(
                            zoom = displayZoom,
                            showPipTracker = tracker,
                            guideMapAspect = mapAspect,
                            // Remap the gravity roll to the upright preview frame so portrait AND
                            // landscape read 0 when level (P6). Gravity-referenced via turns only (A3).
                            // Invalid near face-up/down.
                            levelRollDeg = com.twintake.camera.domain.LevelMath.forDisplay(warp.levelRollDeg, turns, 0),
                            levelValid = warp.levelValid,
                            elapsedSeconds = elapsed ?: it.elapsedSeconds,
                        )
                    }
                    lastZoomPushed = displayZoom
                    lastLevelPush = now
                    lastMapAspect = mapAspect
                    if (elapsed != null) lastElapsed = elapsed
                }
                if (storageTick++ % 60 == 0) {
                    val free = takesRepo.freeBytes()
                    val secs = Bitrates.remainingSeconds(free, s.resolved.portrait, s.resolved.landscape, s.resolved.fps, c?.supportsHevc ?: false, !s.timelapseMode)
                    _state.update { it.copy(storageLabel = TimeFormat.storageDuration(secs)) }
                    // Storage-exhaustion safety: finalize cleanly before the muxer runs out of space and
                    // produces a corrupt MP4. Timelapse writes far less, so it is exempt.
                    if (s.isRecording && !s.timelapseMode && secs <= 5) {
                        stopRecording()
                        _state.update { it.copy(cameraError = "Storage almost full — recording stopped and saved.") }
                    }
                }
                delay(16)
            }
        }
    }

    // ---- PHOTO mode ----

    /** Switch PHOTO/VIDEO. Reconfigures the session on the open device (no reopen); blocked while busy. */
    fun setMode(mode: CaptureMode) {
        val s = _state.value
        if (s.isRecording || s.photo.capturing || s.mode == mode) return
        _state.update {
            it.copy(mode = mode, formatDrawerOpen = false, manualDrawerOpen = false, photo = it.photo.copy(settingsOpen = false))
        }
        viewModelScope.launch { photoSettingsRepo.update { it.copy(lastMode = mode) } }
        if (::engine.isInitialized) {
            // P2: re-select the correct camera. Front/Back <-> single (or a facing change) changes the
            // open device set, so it must REOPEN — never reuse the video session's stale device/routing.
            val target = CameraSelection.targetFor(mode, s.photo.settings.photoFacingFront, s.lensMode, s.facingFront)
            if (CameraSelection.reopenNeeded(openTarget, target)) {
                photoModeConfigured = false
                if (mode == CaptureMode.VIDEO) photoEngine.closeReaders()
                openCamera()   // mode-aware; engine.onOpened reconfigures the photo session when PHOTO
            } else if (mode == CaptureMode.PHOTO) {
                engine.setManual(s.photo.settings.manual)   // preview reflects photo manual controls
                reconfigurePhotoSession()
            } else {
                engine.enterVideoMode()
                photoEngine.closeReaders()
                photoModeConfigured = false
                engine.setManual(s.manual)                  // restore video manual controls
            }
        }
        refreshPhotoOptions()
    }

    /** Build the per-capture config from live zoom/orientation/style so the still matches the preview. */
    private fun currentPhotoConfig(): PhotoConfig? {
        val c = caps ?: return null
        val s = _state.value
        val front = s.activeFacingFront
        val lens = (if (front) c.front else c.back) ?: return null
        val ps = s.photo.settings
        val resolved = PhotoFormatSelection.resolve(ps.resolution, ps.format, ps.rawEnabled, lens.photo)
        val hwMin = lens.zoomMin
        val hwMax = lens.zoomMax
        val trackerOn = ZoomModel.guideActive(displayZoom, s.showPipTracker) && !s.activeFrontBack
        val split = if (trackerOn) com.twintake.camera.domain.ZoomSplit(hwMin, (displayZoom / hwMin).coerceAtLeast(1f))
        else ZoomModel.split(displayZoom, hwMin, hwMax)
        // Multi-frame enhancement burst decision (Iteration 25). Only burst when SR can genuinely help:
        // JPEG (not RAW/HDR), rear lens, and the zoomed crop fits the working budget (so 2× SR adds real
        // resolution rather than downscaling a full-res frame). Off by default; never affects normal shots.
        val enhanceMode = ps.enhance
        val regionLong = maxOf(resolved.captureSize.width, resolved.captureSize.height) * split.glCropScale
        val srFits = regionLong <= com.twintake.camera.photo.PhotoEnhancer.WORK_MAX
        val canBurst = enhanceMode != com.twintake.camera.domain.EnhanceMode.OFF &&
            resolved.format == PhotoFormat.JPEG && !resolved.rawEnabled && !front && srFits
        val burst = if (canBurst && com.twintake.camera.domain.EnhanceMode.shouldEnhance(enhanceMode, displayZoom, com.twintake.camera.domain.EnhanceMode.MIN_FRAMES, 0f))
            com.twintake.camera.domain.EnhanceMode.recommendedFrames(displayZoom, lowLight = false)
                .coerceIn(com.twintake.camera.domain.EnhanceMode.MIN_FRAMES, com.twintake.camera.photo.PhotoEnhancer.MAX_WORK_FRAMES)
        else 1
        return PhotoConfig(
            captureSize = resolved.captureSize,
            format = resolved.format,
            rawEnabled = resolved.rawEnabled,
            rawSize = if (resolved.rawEnabled) lens.photo.maxRaw else null,
            aspects = ps.aspects,
            flash = ps.flash,
            sensorOrientation = lens.sensorOrientation,
            front = front,
            mirrorFront = s.settings.mirrorFront,
            quarterTurns = if (displayTurns in 0..3) displayTurns else s.quarterTurns,
            // Display-referenced upright still (Iteration 24 fix): matches the preview exactly (WYSIWYG).
            // The display rotation is the single source; it is NOT added to gravity (would double-rotate).
            displayRotationDeg = 0,
            glScale = split.glCropScale,
            panX = if (trackerOn) GuideMap.clampPan(s.guidePanX, displayZoom) else 0f,
            panY = if (trackerOn) GuideMap.clampPan(s.guidePanY, displayZoom) else 0f,
            style = ps.style,
            keepOriginal = ps.keepOriginal,
            enhance = enhanceMode,
            burstFrames = burst,
            totalZoom = displayZoom,
        )
    }

    /** (Re)create the JPEG reader for the current resolution and add it to the camera session. */
    private fun reconfigurePhotoSession() {
        if (!::engine.isInitialized || !_state.value.hasPermission) return
        val config = currentPhotoConfig() ?: return
        val surfaces = photoEngine.configure(config, engine.currentCharacteristics())
        engine.enterPhotoMode(surfaces)
        photoModeConfigured = true
    }

    /** Recompute the resolution choices + disabled-option reasons for the active lens. */
    private fun refreshPhotoOptions() {
        val c = caps ?: return
        val s = _state.value
        val lens = if (s.activeFacingFront) c.front else c.back
        val photoCaps = lens?.photo ?: return
        val ps = s.photo.settings
        val resolved = PhotoFormatSelection.resolve(ps.resolution, ps.format, ps.rawEnabled, photoCaps)
        _state.update {
            it.copy(photo = it.photo.copy(
                resolutionChoices = PhotoFormatSelection.resolutionChoices(photoCaps),
                disabledOptions = PhotoFormatSelection.disabledOptions(photoCaps),
                formatOptions = PhotoFormatSelection.formatOptions(photoCaps),
                rawAvailable = !PhotoFormatSelection.disabledOptions(photoCaps).containsKey("raw"),
                photoNotes = resolved.notes,
            ))
        }
    }

    fun onPhotoShutter() {
        val s = _state.value
        if (s.photo.capturing || !s.hasPermission) return
        if (s.countdown != null) { photoCountdownJob?.cancel(); _state.update { it.copy(countdown = null) }; return }
        val timer = s.photo.settings.timerSeconds
        if (timer > 0) startPhotoCountdown(timer) else doPhotoCapture()
    }

    private fun startPhotoCountdown(seconds: Int) {
        photoCountdownJob?.cancel()
        photoCountdownJob = viewModelScope.launch {
            for (i in seconds downTo 1) { _state.update { it.copy(countdown = i) }; delay(1000) }
            _state.update { it.copy(countdown = null) }
            doPhotoCapture()
        }
    }

    private fun doPhotoCapture() {
        val s = _state.value
        if (s.photo.capturing) return
        val config = currentPhotoConfig()
        if (config == null) { _state.update { it.copy(photo = it.photo.copy(photoError = "Camera not ready")) }; return }
        if (!photoModeConfigured) reconfigurePhotoSession()
        val ps = s.photo.settings
        viewModelScope.launch {
            val takeNumber = projectsRepo.nextTakeNumber(s.project)
            val plan = PhotoOutputPlanner.plan(
                s.project, takeNumber, ps.aspects, config.format, config.rawEnabled, ps.keepOriginal,
                config.style, s.settings.dateTimeInFilenames, System.currentTimeMillis(),
            )
            val armed = photoEngine.beginCapture(config, plan, ps.saveToGallery) { result -> handlePhotoResult(result) }
            if (!armed) return@launch
            _state.update { it.copy(photo = it.photo.copy(capturing = true, photoError = null)) }
            val jpegSurface = photoEngine.jpegSurface
            if (jpegSurface == null) { photoEngine.captureFailed("No photo surface"); return@launch }
            engine.capturePhoto(
                config, jpegSurface, photoEngine.rawSurface,
                onCaptureResult = { result -> photoEngine.onCaptureResult(result) },
                onError = { msg -> photoEngine.captureFailed(msg) },
                burstCount = config.burstFrames,
            )
        }
    }

    private fun handlePhotoResult(result: PhotoCaptureResult) {
        if (result.success) {
            val payload = PhotoReviewPayload(result.portrait, result.landscape, result.rawFile, result.project, result.takeNumber)
            // Don't auto-open the viewer (photos are often shot in succession); update the thumbnail.
            _state.update { it.copy(photo = it.photo.copy(capturing = false, saving = false, lastPhoto = payload)) }
        } else {
            _state.update { it.copy(photo = it.photo.copy(capturing = false, saving = false, photoError = result.error ?: "Photo failed")) }
        }
    }

    // Photo preference setters (separate persistence; resolution reconfigures the reader).
    private fun updatePhotoSettings(reconfigure: Boolean = false, transform: (PhotoSettings) -> PhotoSettings) {
        val next = transform(_state.value.photo.settings)
        _state.update { it.copy(photo = it.photo.copy(settings = next)) }
        viewModelScope.launch { photoSettingsRepo.update { next } }
        refreshPhotoOptions()
        if (reconfigure && _state.value.mode == CaptureMode.PHOTO) reconfigurePhotoSession()
    }

    fun setPhotoAspects(a: PhotoAspects) = updatePhotoSettings { it.copy(aspects = a) }
    fun setPhotoResolution(r: PhotoResolution) = updatePhotoSettings(reconfigure = true) { it.copy(resolution = r) }
    // Format/RAW change the capture streams (JPEG_R reader, RAW reader), so reconfigure the session.
    fun setPhotoFormat(f: PhotoFormat) = updatePhotoSettings(reconfigure = true) { it.copy(format = f) }
    fun setPhotoRaw(v: Boolean) = updatePhotoSettings(reconfigure = true) { it.copy(rawEnabled = v) }
    fun setPhotoFlash(f: PhotoFlash) = updatePhotoSettings { it.copy(flash = f) }
    fun cyclePhotoFlash() = updatePhotoSettings {
        val next = when (it.flash) { PhotoFlash.OFF -> PhotoFlash.ON; PhotoFlash.ON -> PhotoFlash.AUTO; PhotoFlash.AUTO -> PhotoFlash.OFF }
        it.copy(flash = next)
    }
    fun setPhotoTimer(t: Int) = updatePhotoSettings { it.copy(timerSeconds = if (t in PhotoSettings.TIMER_OPTIONS) t else 0) }
    fun cyclePhotoTimer() = updatePhotoSettings {
        val opts = PhotoSettings.TIMER_OPTIONS
        val next = opts[(opts.indexOf(it.timerSeconds).coerceAtLeast(0) + 1) % opts.size]
        it.copy(timerSeconds = next)
    }
    fun setPhotoSaveToGallery(v: Boolean) = updatePhotoSettings { it.copy(saveToGallery = v) }
    fun setPhotoKeepOriginal(v: Boolean) = updatePhotoSettings { it.copy(keepOriginal = v) }
    fun setPhotoEnhance(m: com.twintake.camera.domain.EnhanceMode) = updatePhotoSettings { it.copy(enhance = m) }
    fun togglePhotoGrid() = updatePhotoSettings { it.copy(grid = !it.grid) }
    fun togglePhotoSettings() = _state.update { it.copy(photo = it.photo.copy(settingsOpen = !it.photo.settingsOpen)) }

    fun updatePhotoManual(transform: (ManualState) -> ManualState) {
        val next = transform(_state.value.photo.settings.manual)
        updatePhotoSettings { it.copy(manual = next) }
        if (_state.value.mode == CaptureMode.PHOTO && ::engine.isInitialized) engine.setManual(next)
    }
    fun resetPhotoManual() {
        updatePhotoSettings { it.copy(manual = ManualState()) }
        if (_state.value.mode == CaptureMode.PHOTO && ::engine.isInitialized) engine.setManual(ManualState())
    }
    fun setPhotoStylePreset(id: String) = updatePhotoSettings { it.copy(stylePresetId = id) }
    fun setPhotoStylePad(x: Float, y: Float) = updatePhotoSettings { it.copy(stylePadX = x, stylePadY = y) }
    fun setPhotoStyleUndertone(v: Float) = updatePhotoSettings { it.copy(styleUndertone = v) }

    fun consumePhotoReview() = _state.update { it.copy(photo = it.photo.copy(reviewPayload = null)) }
    fun openLastPhoto() {
        val p = _state.value.photo.lastPhoto ?: return
        _state.update { it.copy(photo = it.photo.copy(reviewPayload = p)) }
    }
    fun dismissPhotoError() = _state.update { it.copy(photo = it.photo.copy(photoError = null)) }

    override fun onCleared() {
        tickerJob?.cancel()
        countdownJob?.cancel()
        photoCountdownJob?.cancel()
        orientationListener?.disable()
        displayListener?.let { l ->
            (getApplication<Application>().getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.unregisterDisplayListener(l)
        }
        if (::thermal.isInitialized) thermal.stop()
        if (::gyro.isInitialized) gyro.stop()
        recorder?.stop()
        photoEngine.release()
        if (::engine.isInitialized) engine.release()
        render.release()
        super.onCleared()
    }
}
