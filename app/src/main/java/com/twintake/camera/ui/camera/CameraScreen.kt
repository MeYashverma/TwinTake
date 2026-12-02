package com.twintake.camera.ui.camera

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.OpenInFull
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
import com.twintake.camera.domain.LensMode
import com.twintake.camera.ui.camera.components.BottomControls
import com.twintake.camera.ui.camera.components.CountdownOverlay
import com.twintake.camera.ui.camera.components.FormatDrawer
import com.twintake.camera.ui.camera.components.ManualDrawer
import com.twintake.camera.ui.camera.components.FocusRing
import com.twintake.camera.ui.camera.components.PreviewFrame
import com.twintake.camera.ui.camera.components.PreviewGuides
import com.twintake.camera.ui.camera.components.ProjectSheet
import com.twintake.camera.ui.camera.components.RecordingStatus
import com.twintake.camera.ui.camera.components.TeleprompterOverlay
import com.twintake.camera.ui.camera.components.TeleprompterSheet
import com.twintake.camera.ui.camera.components.TopBar
import com.twintake.camera.ui.camera.components.ZoomBar
import com.twintake.camera.ui.camera.components.ZoomTrackerFrame
import com.twintake.camera.ui.components.Banner
import com.twintake.camera.ui.components.HudPill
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
    val frontBack = state.lensMode == LensMode.FRONT_BACK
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
            // Center region (between the bars) bounds in root px, reported by the HUD spacer below.
            var stage by remember { mutableStateOf(Rect.Zero) }

            // Persistent preview surfaces, positioned by layout. Always composed -> no black frames.
            PreviewStage(state, viewModel, stage, screenW, screenH, frontBack, pip)

            Column(Modifier.fillMaxSize().displayCutoutPadding().statusBarsPadding().navigationBarsPadding()) {
                TopBar(
                    state = state,
                    onFormatDrawer = viewModel::toggleFormatDrawer,
                    onFlash = viewModel::toggleTorch,
                    onTeleprompter = viewModel::onTeleprompterButton,
                    onTimelapse = viewModel::toggleTimelapse,
                    onFlip = viewModel::flipCamera,
                    onSettings = onSettings,
                )
                FormatDrawer(
                    state = state,
                    onPortrait = viewModel::setPortraitRes,
                    onLandscape = viewModel::setLandscapeRes,
                    onFps = viewModel::setFps,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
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
                }

                // Transparent center spacer: measures the stage and hosts the AE/AF badge.
                Box(
                    Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { stage = it.boundsInRoot() },
                ) {
                    if (state.aeAfLock) AeAfLockBadge(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
                }

                ManualDrawer(state = state, onChange = viewModel::updateManual, onReset = viewModel::resetManual, modifier = Modifier.padding(horizontal = 12.dp))
                ZoomBar(state = state, onZoom = viewModel::setZoomTarget, onPreset = viewModel::zoomPreset, modifier = Modifier.padding(horizontal = 16.dp))
                BottomControls(
                    state = state,
                    onShutter = viewModel::onShutter,
                    onPauseResume = viewModel::onPauseResume,
                    onManual = viewModel::toggleManualDrawer,
                    onLastReview = viewModel::openLastReview,
                    onLensMode = viewModel::setLensMode,
                    onToggleLayout = viewModel::toggleLayout,
                )
            }

            if (state.teleprompterOn) {
                TeleprompterOverlay(
                    text = state.settings.teleprompterText, speed = state.settings.teleprompterSpeed,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 96.dp, start = 16.dp, end = 16.dp),
                )
            }
            state.countdown?.let { CountdownOverlay(it) }
            if (!state.hasPermission) PermissionRationale(Modifier.align(Alignment.Center))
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
    var miniDrag by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(pip, frontBack) { miniDrag = Offset.Zero }

    val geoA: Geo
    val geoB: Geo
    if (pip) {
        geoA = containGeo(screenW, screenH, 9f / 16f)                 // full-screen 9:16 main
        geoB = miniGeo(stage, portrait = frontBack, drag = miniDrag)  // 16:9 Single / 9:16 Front mini
    } else if (frontBack) {
        val (a, b) = sideBySideGeo(stage, gap); geoA = a; geoB = b
    } else {
        val (a, b) = stackedGeo(stage, gap); geoA = a; geoB = b
    }

    // A = main / top / left (portrait crop). Always gesture-enabled.
    PreviewSurface(
        geo = geoA, slotA = true, viewModel = viewModel, state = state,
        mediaOverlay = false, corner = if (pip) 0.dp else 18.dp,
        rollDeg = state.levelRollDeg, showGrid = state.settings.overlayGrid,
        showCrosshair = state.settings.overlayCrosshair, showLevel = state.settings.overlayLevel,
        gestures = true,
    )
    // B = mini / bottom / right. Draggable + expand icon in PiP; plain panel in Split.
    PreviewSurface(
        geo = geoB, slotA = false, viewModel = viewModel, state = state,
        mediaOverlay = true, corner = 16.dp,
        rollDeg = 0f, showGrid = state.settings.overlayGrid, showCrosshair = true, showLevel = false,
        gestures = false,
        extraModifier = if (pip) Modifier.pointerInput(stage) {
            detectDragGestures { change, amount ->
                change.consume()
                miniDrag = Offset(miniDrag.x + amount.x, miniDrag.y + amount.y)
            }
        } else Modifier,
        showExpand = pip, onExpand = { viewModel.toggleLayout() },
    )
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
        PreviewSurfaceView(slotA, viewModel, Modifier.fillMaxSize(), mediaOverlay)
        PreviewGuides(rollDeg = rollDeg, showGrid = showGrid, showCrosshair = showCrosshair, showLevel = showLevel, modifier = Modifier.fillMaxSize())
        if (slotA) FocusRing(state.focusTap, Modifier.fillMaxSize())
        if (slotA && state.showPipTracker) ZoomTrackerFrame(state.sensorW, state.sensorH, Modifier.fillMaxSize())
        PreviewFrame(recording = state.isRecording, corner = corner, modifier = Modifier.fillMaxSize())
        if (gestures) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) } }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { o -> viewModel.tapFocusPreview(o.x / size.width, o.y / size.height, portrait = true) },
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

/** A SurfaceView bound to one preview slot (A or B); mediaOverlay lifts the mini above the main. */
@Composable
private fun PreviewSurfaceView(slotA: Boolean, viewModel: CameraViewModel, modifier: Modifier = Modifier, mediaOverlay: Boolean = false) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                if (mediaOverlay) setZOrderMediaOverlay(true)
                holder.addCallback(object : SurfaceHolder.Callback {
                    private fun attach(s: Surface?) { if (slotA) viewModel.attachPreviewA(s) else viewModel.attachPreviewB(s) }
                    override fun surfaceCreated(holder: SurfaceHolder) { attach(holder.surface) }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { attach(holder.surface) }
                    override fun surfaceDestroyed(holder: SurfaceHolder) { attach(null) }
                })
            }
        },
    )
}

// ---- Geometry helpers (pure, pixel space) ----

/** Contain a w/h aspect within the screen, centered (full-screen main preview). */
private fun containGeo(screenW: Float, screenH: Float, aspect: Float): Geo {
    var w = screenW
    var h = w / aspect
    if (h > screenH) { h = screenH; w = h * aspect }
    return Geo((screenW - w) / 2f, (screenH - h) / 2f, w, h)
}

/** Floating mini, default middle-right of the stage, draggable (clamped inside the stage). */
private fun miniGeo(stage: Rect, portrait: Boolean, drag: Offset): Geo {
    val aspect = if (portrait) 9f / 16f else 16f / 9f
    val stageW = stage.width
    val stageH = stage.height
    var w = stageW * (if (portrait) 0.30f else 0.42f)
    var h = w / aspect
    val maxH = stageH * 0.5f
    if (h > maxH) { h = maxH; w = h * aspect }
    val margin = stageW * 0.04f
    val defX = stage.right - w - margin
    // Default slightly ABOVE the vertical center (middle-right of the viewfinder) so the mini never
    // touches the 30x/100x zoom pills below it. Still draggable anywhere inside the stage.
    val defY = stage.top + (stageH - h) * 0.40f
    val minX = stage.left + margin
    val maxX = (stage.right - w - margin).coerceAtLeast(minX)
    val minY = stage.top + margin
    val maxY = (stage.bottom - h - margin).coerceAtLeast(minY)
    return Geo((defX + drag.x).coerceIn(minX, maxX), (defY + drag.y).coerceIn(minY, maxY), w, h)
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
