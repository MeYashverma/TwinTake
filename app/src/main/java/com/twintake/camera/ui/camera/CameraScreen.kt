package com.twintake.camera.ui.camera

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.LensMode
import com.twintake.camera.ui.camera.components.BottomControls
import com.twintake.camera.ui.camera.components.ModeSelector
import com.twintake.camera.ui.camera.components.PhotoBottomControls
import com.twintake.camera.ui.camera.components.PhotoSettingsDrawer
import com.twintake.camera.ui.camera.components.PhotoShutter
import com.twintake.camera.ui.camera.components.ShutterButton
import com.twintake.camera.ui.camera.components.CountdownOverlay
import com.twintake.camera.ui.camera.components.FormatDrawer
import com.twintake.camera.ui.camera.components.ManualDrawer
import com.twintake.camera.ui.camera.components.FocusRing
import com.twintake.camera.ui.camera.components.PreviewFrame
import com.twintake.camera.ui.camera.components.PreviewGuides
import com.twintake.camera.ui.camera.components.ProjectSheet
import com.twintake.camera.ui.camera.components.RecordingStatus
import com.twintake.camera.ui.camera.components.StylesSheet
import com.twintake.camera.ui.camera.components.TeleprompterOverlay
import com.twintake.camera.ui.camera.components.TeleprompterSheet
import com.twintake.camera.ui.camera.components.TopBar
import com.twintake.camera.ui.camera.components.ViewfinderCorners
import com.twintake.camera.ui.camera.components.ZoomBar
import com.twintake.camera.ui.components.Banner
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.components.HudPill
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TwinTakeTheme
import com.twintake.camera.ui.theme.WarnAmber
import kotlin.math.roundToInt

/**
 * ContentCam-style viewfinder with TWO layouts in BOTH camera modes, toggled by the Layout Switcher
 * (right of Record) and by the PiP expand icon:
 *  - PiP (default): full-screen 9:16 main + a draggable, center-cropped mini (16:9 Single / 9:16 Front).
 *  - Split: Single stacks 9:16 over 16:9; Front/Back places Back | Front side by side.
 *
 * The two preview SurfaceViews are PERSISTENT (always composed) and only re-positioned/re-sized on a
 * layout toggle — the Camera2/GL pipeline never stops and surfaces are never destroyed/recreated, so
 * switching is instant with zero black frames. GL center-crops each feed to its surface aspect, so
 * nothing is ever stretched. The HUD overlays on top; the center region between the bars is measured
 * and used to place the Split panels / mini so they never overlap the zoom bar or Record button.
 */
@Composable
fun CameraScreen(viewModel: CameraViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val frontBack = state.activeFrontBack
    val pip = state.layout == PreviewLayout.PIP

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onActivityResume()
                Lifecycle.Event.ON_PAUSE -> viewModel.onActivityPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onActivityPause()
        }
    }

    TwinTakeTheme(forceDark = true) {
        BoxWithConstraints(Modifier.fillMaxSize().background(CameraBlack)) {
            val density = LocalDensity.current
            val screenW = with(density) { maxWidth.toPx() }
            val screenH = with(density) { maxHeight.toPx() }
            // Center region (between the bars) bounds in root px, reported by the HUD below.
            var stage by remember { mutableStateOf(Rect.Zero) }

            // Persistent preview surfaces, positioned by layout. Always composed -> no black frames.
            PreviewStage(state, viewModel, stage, screenW, screenH, frontBack, pip)

            // Readability scrims: soft top/bottom gradients so HUD controls stay legible over bright scenes.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )

            Column(Modifier.fillMaxSize().displayCutoutPadding().statusBarsPadding().navigationBarsPadding()) {
                val photoMode = state.mode == CaptureMode.PHOTO
                TopBar(
                    state = state,
                    onFormatDrawer = { if (photoMode) viewModel.togglePhotoSettings() else viewModel.toggleFormatDrawer() },
                    onFlash = viewModel::toggleTorch,
                    onTeleprompter = viewModel::onTeleprompterButton,
                    onTimelapse = viewModel::toggleTimelapse,
                    onFlip = viewModel::flipCamera,
                    onSettings = onSettings,
                    onStyles = viewModel::toggleStyles,
                )
                if (photoMode) {
                    PhotoSettingsDrawer(
                        state = state,
                        onResolution = viewModel::setPhotoResolution,
                        onFormat = viewModel::setPhotoFormat,
                        onRaw = { v -> viewModel.setPhotoRaw(v) },
                        onSaveToGallery = { v -> viewModel.setPhotoSaveToGallery(v) },
                        onKeepOriginal = { v -> viewModel.setPhotoKeepOriginal(v) },
                        onEnhance = viewModel::setPhotoEnhance,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                } else {
                    FormatDrawer(
                        state = state,
                        onPortrait = viewModel::setPortraitRes,
                        onLandscape = viewModel::setLandscapeRes,
                        onFps = viewModel::setFps,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HudPill(text = state.project, onClick = viewModel::toggleProjectSheet, trailing = {
                        Icon(Icons.Filled.Folder, null, tint = Muted, modifier = Modifier.height(16.dp))
                    })
                    RecordingStatus(state = state, onStop = viewModel::onShutter)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.thermalBanner?.let { Banner(it, color = WarnAmber) }
                    state.formatNotes.forEach { Banner(it, color = WarnAmber, onDismiss = viewModel::dismissFormatNotes) }
                    state.cameraError?.let { Banner(it, color = RecordRed, onDismiss = viewModel::dismissError) }
                    state.photo.photoError?.let { Banner(it, color = RecordRed, onDismiss = viewModel::dismissPhotoError) }
                }

                // Transparent center spacer: measures the stage and hosts the AE/AF badge.
                Box(
                    Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { stage = it.boundsInRoot() },
                ) {
                    if (state.aeAfLock) AeAfLockBadge(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
                }

                ManualDrawer(
                    state = state,
                    onChange = if (photoMode) viewModel::updatePhotoManual else viewModel::updateManual,
                    onReset = if (photoMode) viewModel::resetPhotoManual else viewModel::resetManual,
                    manualOverride = if (photoMode) state.photo.settings.manual else null,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                ZoomBar(state = state, onZoom = viewModel::setZoomTarget, onPreset = viewModel::zoomPreset, modifier = Modifier.padding(horizontal = 16.dp))
                if (photoMode) {
                    PhotoBottomControls(
                        state = state,
                        onShutter = viewModel::onShutter,
                        onManual = viewModel::toggleManualDrawer,
                        onLastPhoto = viewModel::openLastPhoto,
                        onAspect = viewModel::setPhotoAspects,
                        onFlash = viewModel::cyclePhotoFlash,
                        onTimer = viewModel::cyclePhotoTimer,
                        onGrid = viewModel::togglePhotoGrid,
                        onSettings = viewModel::togglePhotoSettings,
                        onToggleLayout = viewModel::toggleLayout,
                    )
                } else {
                    BottomControls(
                        state = state,
                        onShutter = viewModel::onShutter,
                        onPauseResume = viewModel::onPauseResume,
                        onManual = viewModel::toggleManualDrawer,
                        onLastReview = viewModel::openLastReview,
                        onLensMode = viewModel::setLensMode,
                        onToggleLayout = viewModel::toggleLayout,
                        onCycleAspect = viewModel::cycleFrontBackAspect,
                    )
                }
                Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                    ModeSelector(mode = state.mode, enabled = !state.isRecording && !state.photo.capturing, onSelect = viewModel::setMode)
                }
            }

            if (state.teleprompterOn) {
                TeleprompterOverlay(
                    text = state.settings.teleprompterText, speed = state.settings.teleprompterSpeed,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 96.dp, start = 16.dp, end = 16.dp),
                )
            }
            state.countdown?.let { CountdownOverlay(it) }
            if (!state.hasPermission) PermissionRationale(Modifier.align(Alignment.Center))

            // Photographic Styles tuner (Iteration 17): liquid-glass sheet over the lower viewfinder.
            if (state.stylesOpen) {
                val photoMode = state.mode == CaptureMode.PHOTO
                val ps = state.photo.settings
                StylesSheet(
                    presetId = if (photoMode) ps.stylePresetId else state.stylePresetId,
                    padX = if (photoMode) ps.stylePadX else state.stylePadX,
                    padY = if (photoMode) ps.stylePadY else state.stylePadY,
                    undertone = if (photoMode) ps.styleUndertone else state.styleUndertone,
                    onPreset = if (photoMode) viewModel::setPhotoStylePreset else viewModel::setStylePreset,
                    onPad = if (photoMode) viewModel::setPhotoStylePad else viewModel::setStylePad,
                    onUndertone = if (photoMode) viewModel::setPhotoStyleUndertone else viewModel::setStyleUndertone,
                    onClose = viewModel::toggleStyles,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 118.dp),
                )
            }
        }

        if (state.projectSheetOpen) ProjectSheet(state, viewModel::selectProject, viewModel::createProject, viewModel::toggleProjectSheet)
        if (state.teleprompterSheetOpen) TeleprompterSheet(state, viewModel::saveTeleprompter, viewModel::toggleTeleprompterSheet)
    }
}

/** Absolute pixel geometry of one preview surface within the root. */
private data class Geo(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * The two persistent preview surfaces. Geometry is recomputed from the layout + measured stage, but
 * the SurfaceView instances (A and B) are stable call sites, so toggling PiP/Split only resizes them.
 */
@Composable
private fun PreviewStage(
    state: CameraUiState,
    viewModel: CameraViewModel,
    stage: Rect,
    screenW: Float,
    screenH: Float,
    frontBack: Boolean,
    pip: Boolean,
) {
    if (stage == Rect.Zero || screenW <= 0f || screenH <= 0f) return
    val density = LocalDensity.current
    val gap = with(density) { 10.dp.toPx() }
    // PiP mini size/position live in the ViewModel so they persist across mode + orientation changes.
    val miniDrag = Offset(state.pipOffsetX, state.pipOffsetY)

    val geoA: Geo
    val geoB: Geo
    if (pip) {
        // Main = back with its assigned aspect; mini = front (Front/Back) or the 16:9 crop (Single).
        // Orientation-aware (Iteration 24 P4): the main window is portrait (9:16) when held upright and
        // landscape (16:9) when held sideways, so it fills the viewfinder naturally in both — never a
        // narrow portrait strip letterboxed in landscape. The gravity-upright content cover-crops to it.
        val landscape = screenW > screenH
        val mainAspect = if (frontBack) state.frontBackAspect.backAspect() else if (landscape) 16f / 9f else 9f / 16f
        val miniPortrait = if (frontBack) state.frontBackAspect.frontAspect() < 1f else false
        geoA = containGeo(screenW, screenH, mainAspect)
        geoB = miniGeo(stage, portrait = miniPortrait, drag = miniDrag, scale = state.pipScale)
    } else if (frontBack) {
        // Independent aspects (P9): BOTH_PORTRAIT side-by-side; mixed uses the 9:16-over-16:9 stack,
        // swapping which slot is the wide panel so each camera gets its assigned aspect.
        when (state.frontBackAspect) {
            com.twintake.camera.domain.FrontBackAspect.BOTH_PORTRAIT -> {
                val (a, b) = sideBySideGeo(stage, gap); geoA = a; geoB = b
            }
            com.twintake.camera.domain.FrontBackAspect.FRONT_WIDE -> {
                val (a, b) = stackedGeo(stage, gap); geoA = a; geoB = b   // back 9:16 top, front 16:9 bottom
            }
            com.twintake.camera.domain.FrontBackAspect.BACK_WIDE -> {
                val (b, a) = stackedGeo(stage, gap); geoA = a; geoB = b   // back 16:9 bottom, front 9:16 top
            }
        }
    } else {
        val (a, b) = stackedGeo(stage, gap); geoA = a; geoB = b
    }

    // A = main / top / left (portrait crop). Always gesture-enabled.
    PreviewSurface(
        geo = geoA, slotA = true, viewModel = viewModel, state = state,
        mediaOverlay = false, corner = if (pip) 0.dp else 18.dp,
        rollDeg = state.levelRollDeg, showGrid = if (state.mode == CaptureMode.PHOTO) state.photo.settings.grid else state.settings.overlayGrid,
        showCrosshair = state.settings.overlayCrosshair, showLevel = state.settings.overlayLevel,
        gestures = true,
    )
    // B = mini / bottom / right. Draggable + expand icon in PiP; plain panel in Split.
    PreviewSurface(
        geo = geoB, slotA = false, viewModel = viewModel, state = state,
        mediaOverlay = true, corner = if (pip) 16.dp else 0.dp,
        rollDeg = 0f, showGrid = state.settings.overlayGrid, showCrosshair = true, showLevel = false,
        gestures = false,
        // One transform detector handles both single-finger drag (reposition) and pinch (resize),
        // so the two gestures never fight; double-tap restores the default size + position (P8).
        extraModifier = if (pip) Modifier
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (zoom != 1f) viewModel.resizePip(zoom)
                    if (pan != Offset.Zero) viewModel.dragPip(pan.x, pan.y)
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { viewModel.resetPip() }) }
        else Modifier,
        showExpand = pip, onExpand = { viewModel.toggleLayout() },
    )

    // Rounded-corner radii (px) for the GL content rounding. The mini is rounded only when it FLOATS
    // (PiP); in Split it is a full square panel on the black stage (radius 0 -> no black corners). The
    // guide map is always a floating rounded window. Pushed to the renderer so content + border match.
    val miniCorner = if (pip) 16.dp else 0.dp
    val mapCorner = 12.dp
    val miniRadiusPx = with(density) { miniCorner.toPx() }
    val showGuide = state.showPipTracker && !frontBack
    val guideGeo = if (showGuide) guideMapGeo(stage, state.guideMapAspect, state.guideExpanded, Offset(state.guideOffsetX, state.guideOffsetY)) else null
    val mapRadiusPx = if (guideGeo != null) with(density) { mapCorner.toPx() } else 0f
    androidx.compose.runtime.SideEffect { viewModel.setOverlayRadii(miniRadiusPx, mapRadiusPx) }

    // Zoom guide map (P2): a separate floating wide overview + yellow crop rect, clear of the PiP mini
    // (middle-right) and the zoom bar (below the stage). Default upper-left; draggable + expandable.
    if (guideGeo != null) {
        GuideMapWindow(
            geo = guideGeo, corner = mapCorner, viewModel = viewModel,
            expanded = state.guideExpanded, recording = state.isRecording, zoom = state.zoom,
        )
    }
}

/** Floating zoom guide-map window: a TextureView (previewC) whose GL content is the wide overview +
 *  yellow crop rect, rounded in GL (transparent corners). Tap to recenter the crop, drag to move the
 *  window, double-tap to reset, expand icon to enlarge. Never recorded; separate from the PiP (P2). */
@Composable
private fun GuideMapWindow(
    geo: Geo,
    corner: Dp,
    viewModel: CameraViewModel,
    expanded: Boolean,
    recording: Boolean,
    zoom: Float,
) {
    val density = LocalDensity.current
    val wDp = with(density) { geo.w.toDp() }
    val hDp = with(density) { geo.h.toDp() }
    if (wDp <= 0.dp || hDp <= 0.dp) return
    Box(
        Modifier
            .offset { IntOffset(geo.x.roundToInt(), geo.y.roundToInt()) }
            .size(wDp, hDp),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false   // GL rounded corners are alpha-0 -> reveal the main preview (P3)
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            surface = Surface(st).also { viewModel.attachPreviewC(it) }
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            viewModel.attachPreviewC(null); surface?.release(); surface = null; return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
        )
        // Gesture layer over the map: DRAG pans the real crop toward the finger (P1), tap recenters,
        // double-tap resets. Window repositioning lives on the hand handle below, so the two never fight.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val p = change.position
                        viewModel.dragGuidePan(p.x / size.width.toFloat(), p.y / size.height.toFloat())
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { o -> viewModel.tapGuideMap(o.x / size.width, o.y / size.height) },
                        onDoubleTap = { viewModel.resetGuide() },
                    )
                },
        )
        // Hairline rounded border (content is already rounded in GL). Red while recording.
        PreviewFrame(recording = recording, corner = corner, fillCorners = false, modifier = Modifier.fillMaxSize())
        // Hand handle (top-left): drag here to MOVE the window (not pan the crop).
        Box(
            Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.45f))
                .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); viewModel.dragGuide(drag.x, drag.y) } },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.PanTool, "Move guide map", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(13.dp)) }
        // Expand/collapse icon (top-right of the map), clear of the framing rect which sits centrally.
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp)
                .size(22.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .pointerInput(Unit) { detectTapGestures(onTap = { viewModel.toggleGuideExpanded() }) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (expanded) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                if (expanded) "Collapse guide map" else "Expand guide map",
                tint = Color.White, modifier = Modifier.size(13.dp),
            )
        }
        // Live zoom readout (bottom-center) so the magnification is always legible, even at 100x.
        val zoomLabel = if (zoom < 10f) String.format("%.1f", zoom) else String.format("%.0f", zoom)
        Box(
            Modifier.align(Alignment.BottomCenter).padding(4.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) { Text("${zoomLabel}×", color = Color.White, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Guide-map geometry: compact floating window sized to the upright full-feed aspect (so the overview
 *  shows the whole wide scene). Default upper-left of the stage, clear of the middle-right PiP mini and
 *  the zoom bar below; draggable anywhere inside the stage. Expanded ~1.7x larger (P2). */
private fun guideMapGeo(stage: Rect, aspect: Float, expanded: Boolean, drag: Offset): Geo {
    val stageW = stage.width
    val stageH = stage.height
    val a = if (aspect > 0f) aspect else 0.75f
    var w = stageW * (if (expanded) 0.58f else 0.34f)
    var h = w / a
    val maxH = stageH * (if (expanded) 0.62f else 0.42f)
    if (h > maxH) { h = maxH; w = h * a }
    val margin = stageW * 0.04f
    val defX = stage.left + margin
    val defY = stage.top + margin
    // Same shared clamp as the PiP mini (P6): rotation repositions the guide window inside the new
    // stage without resetting the user's drag offset or the real crop it shows.
    val (cx, cy) = com.twintake.camera.domain.UiLayout.clampWindowOrigin(
        defX + drag.x - stage.left - margin, defY + drag.y - stage.top - margin,
        w, h, stageW - 2f * margin, stageH - 2f * margin,
    )
    return Geo(stage.left + margin + cx, stage.top + margin + cy, w, h)
}

/** One preview surface: SurfaceView + guides + rounded frame + optional gestures/overlay. */
@Composable
private fun PreviewSurface(
    geo: Geo,
    slotA: Boolean,
    viewModel: CameraViewModel,
    state: CameraUiState,
    mediaOverlay: Boolean,
    corner: Dp,
    rollDeg: Float,
    showGrid: Boolean,
    showCrosshair: Boolean,
    showLevel: Boolean,
    gestures: Boolean,
    extraModifier: Modifier = Modifier,
    showExpand: Boolean = false,
    onExpand: () -> Unit = {},
) {
    val density = LocalDensity.current
    val wDp = with(density) { geo.w.toDp() }
    val hDp = with(density) { geo.h.toDp() }
    if (wDp <= 0.dp || hDp <= 0.dp) return
    Box(
        Modifier
            .offset { IntOffset(geo.x.roundToInt(), geo.y.roundToInt()) }
            .size(wDp, hDp)
            .then(extraModifier),
    ) {
        PreviewSurfaceView(slotA, viewModel, Modifier.fillMaxSize(), mediaOverlay, corner = corner)
        PreviewGuides(rollDeg = rollDeg, showGrid = showGrid, showCrosshair = showCrosshair, showLevel = showLevel, levelValid = state.levelValid, modifier = Modifier.fillMaxSize())
        if (slotA) FocusRing(state.focusTap, Modifier.fillMaxSize())
        if (slotA) ViewfinderCorners(Modifier.fillMaxSize())
        // Slot B is a TextureView whose live content is rounded IN GL with a transparent clear (alpha-0
        // corners reveal the main preview), so only stroke its border here. Slot A is a SurfaceView on
        // the black stage, so paint the corner slivers with the stage background.
        PreviewFrame(recording = state.isRecording, corner = corner, fillCorners = slotA, modifier = Modifier.fillMaxSize())
        if (gestures) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) } }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { o -> viewModel.tapFocusPreview(o.x / size.width, o.y / size.height, size.width.toFloat() / size.height.toFloat()) },
                            onLongPress = { viewModel.toggleAeAfLock() },
                        )
                    },
            )
        }
        if (showExpand) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .size(28.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.5f))
                    .pointerInput(Unit) { detectTapGestures(onTap = { onExpand() }) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.OpenInFull, "Expand to split view", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Preview slot widget. Slot A (the main view) stays a SurfaceView for lowest latency. Slot B (the
 * PiP mini / second Split panel) is a TextureView: it composites WITHIN the view hierarchy, so a
 * rounded outline genuinely clips the live content (P7) — the mini's corners reveal the main preview
 * behind it instead of painting black wedges over it. The GL pipeline is unchanged; only the widget
 * differs. The SurfaceTexture-backed Surface is reused across resizes (zero black frames on toggle).
 */
@Composable
private fun PreviewSurfaceView(
    slotA: Boolean,
    viewModel: CameraViewModel,
    modifier: Modifier = Modifier,
    mediaOverlay: Boolean = false,
    corner: Dp = 0.dp,
) {
    if (slotA) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) { viewModel.attachPreviewA(holder.surface) }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { viewModel.attachPreviewA(holder.surface) }
                        override fun surfaceDestroyed(holder: SurfaceHolder) { viewModel.attachPreviewA(null) }
                    })
                }
            },
        )
    } else {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                TextureView(ctx).apply {
                    // Transparent so the GL rounded corners (alpha-0 via SDF discard + transparent clear)
                    // reveal the main SurfaceView preview behind them — never black wedges (P3). No
                    // clipToOutline: that clipped over an opaque-black GL clear and exposed black corners.
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            surface = Surface(st).also { viewModel.attachPreviewB(it) }
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            // Same SurfaceTexture/Surface stays valid; GL re-queries the size each frame.
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            viewModel.attachPreviewB(null)
                            surface?.release(); surface = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
        )
    }
}

// ---- Geometry helpers (pure, pixel space) ----

/** Contain a w/h aspect within the screen, centered (full-screen main preview). */
private fun containGeo(screenW: Float, screenH: Float, aspect: Float): Geo {
    var w = screenW
    var h = w / aspect
    if (h > screenH) { h = screenH; w = h * aspect }
    return Geo((screenW - w) / 2f, (screenH - h) / 2f, w, h)
}

/** Floating mini, default middle-right of the stage, draggable + pinch-resizable (clamped on-screen).
 *  Aspect is fixed (9:16 front / 16:9 single); scale only changes size, never proportions (P8). */
private fun miniGeo(stage: Rect, portrait: Boolean, drag: Offset, scale: Float = 1f): Geo {
    val aspect = if (portrait) 9f / 16f else 16f / 9f
    val stageW = stage.width
    val stageH = stage.height
    var w = com.twintake.camera.domain.PipMath.miniWidth(stageW, if (portrait) 0.30f else 0.42f, scale, 0.70f)
    var h = w / aspect
    val maxH = stageH * 0.6f
    if (h > maxH) { h = maxH; w = h * aspect }
    val margin = stageW * 0.04f
    val defX = stage.right - w - margin
    // Default slightly ABOVE the vertical center (middle-right of the viewfinder) so the mini never
    // touches the 30x/100x zoom pills below it. Still draggable anywhere inside the stage.
    val defY = stage.top + (stageH - h) * 0.40f
    // Clamp inside the stage via the shared unit-tested model (Iteration 24 P6): when a rotation
    // reshapes the stage the window is repositioned, never clipped. The drag offset lives in the
    // ViewModel and is preserved across rotation — only the clamped origin is recomputed.
    val (cx, cy) = com.twintake.camera.domain.UiLayout.clampWindowOrigin(
        defX + drag.x - stage.left - margin, defY + drag.y - stage.top - margin,
        w, h, stageW - 2f * margin, stageH - 2f * margin,
    )
    return Geo(stage.left + margin + cx, stage.top + margin + cy, w, h)
}

/** Single Lens Split: 9:16 stacked over 16:9, centered in the stage. */
private fun stackedGeo(stage: Rect, gap: Float): Pair<Geo, Geo> {
    val stageW = stage.width
    val stageH = stage.height
    val availH = (stageH - gap).coerceAtLeast(0f)
    // ContentCam split: a full-width 16:9 box at the bottom, and the 9:16 box fills ALL the remaining
    // height above it (larger/taller than before, no empty space). The bottom is capped at 38% of the
    // height so the top always keeps the majority of the stage.
    var botW = stageW
    var botH = botW * 9f / 16f
    val botCap = availH * 0.38f
    if (botH > botCap) { botH = botCap; botW = botH * 16f / 9f }
    var topH = (availH - botH).coerceAtLeast(0f)
    var topW = topH * 9f / 16f
    if (topW > stageW) { topW = stageW; topH = topW * 16f / 9f }
    val totalH = topH + gap + botH
    val startY = stage.top + (stageH - totalH) / 2f
    val topX = stage.left + (stageW - topW) / 2f
    val botX = stage.left + (stageW - botW) / 2f
    return Geo(topX, startY, topW, topH) to Geo(botX, startY + topH + gap, botW, botH)
}

/** Front/Back Split: Back | Front side-by-side 9:16, centered in the stage. */
private fun sideBySideGeo(stage: Rect, gap: Float): Pair<Geo, Geo> {
    val stageW = stage.width
    val stageH = stage.height
    var w = (stageW - gap) / 2f
    var h = w * 16f / 9f
    if (h > stageH) { h = stageH; w = h * 9f / 16f }
    val totalW = w * 2f + gap
    val startX = stage.left + (stageW - totalW) / 2f
    val y = stage.top + (stageH - h) / 2f
    return Geo(startX, y, w, h) to Geo(startX + w + gap, y, w, h)
}

/** Yellow AE/AF LOCK badge at the top of the viewfinder (tap-and-hold the preview to toggle). */
@Composable
private fun AeAfLockBadge(modifier: Modifier = Modifier) {
    Text(
        "AE/AF LOCK",
        style = MaterialTheme.typography.labelMedium,
        color = Color.Black,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(WarnAmber).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PermissionRationale(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Camera & microphone access", style = MaterialTheme.typography.titleMedium, color = OnCamera)
        Text("TwinTake needs the camera and microphone to record your takes. Grant access to start.", style = MaterialTheme.typography.bodyMedium, color = Muted)
    }
}
