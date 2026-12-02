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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
import com.twintake.camera.ui.camera.components.PreviewFrame
import com.twintake.camera.ui.camera.components.PreviewGuides
import com.twintake.camera.ui.camera.components.ProjectSheet
import com.twintake.camera.ui.camera.components.RecordingStatus
import com.twintake.camera.ui.camera.components.TeleprompterOverlay
import com.twintake.camera.ui.camera.components.TeleprompterSheet
import com.twintake.camera.ui.camera.components.TopBar
import com.twintake.camera.ui.camera.components.ZoomControls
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
 * ContentCam-style viewfinder. Two layouts, switchable in BOTH camera modes via the Layout Switcher
 * (right of Record):
 *  - PiP (default): a full-screen edge-to-edge main preview behind the translucent HUD bars, plus a
 *    floating, draggable mini (rounded corners, subtle border, own crosshair/grid, expand/swap icon).
 *  - Split: two centered panels — Single Lens stacks 9:16 over 16:9; Front/Back places Back | Front
 *    side by side. Panels live between the bars so they never overlap the zoom pills / Record button.
 * The GL renderer draws each output's exact crop into its surface, so every panel is WYSIWYG.
 */
@Composable
fun CameraScreen(viewModel: CameraViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val frontBack = state.lensMode == LensMode.FRONT_BACK
    val pip = state.layout == PreviewLayout.PIP

    // Open the camera on resume, close on pause; also close when this screen leaves composition
    // (navigating to Settings/Review) so the device is never held while invisible.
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
        Box(Modifier.fillMaxSize().background(CameraBlack)) {
            // PiP main preview: full-screen, behind the translucent HUD.
            if (pip) {
                val mainPortrait = if (frontBack) true else !state.previewSwapped
                MainPreview(
                    state = state, viewModel = viewModel,
                    slotA = !state.previewSwapped, portrait = mainPortrait,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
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

                // Center region: Split panels, or the floating PiP mini + AE/AF badge.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val regionW = maxWidth
                    val regionH = maxHeight
                    if (state.aeAfLock) {
                        AeAfLockBadge(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
                    }
                    if (pip) {
                        val miniPortrait = if (frontBack) true else state.previewSwapped
                        PipMini(
                            state = state, viewModel = viewModel,
                            slotA = state.previewSwapped, portrait = miniPortrait,
                            regionW = regionW, regionH = regionH,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                        )
                    } else {
                        SplitPanels(state, viewModel, frontBack, regionW, regionH, Modifier.fillMaxSize())
                    }
                }

                ManualDrawer(state = state, onChange = viewModel::updateManual, onReset = viewModel::resetManual, modifier = Modifier.padding(horizontal = 12.dp))
                ZoomControls(state = state, onZoom = viewModel::setZoomTarget, onPreset = viewModel::zoomPreset, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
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

/**
 * A SurfaceView bound to one preview slot (A or B). [mediaOverlay] lifts the mini above the main
 * preview surface (both stay below the Compose HUD/guides) so overlapping PiP surfaces stack right.
 */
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

/** Full-screen main preview, shaped to its output aspect (contain, centered) with guides + gestures. */
@Composable
private fun MainPreview(
    state: CameraUiState,
    viewModel: CameraViewModel,
    slotA: Boolean,
    portrait: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val aspect = if (portrait) 9f / 16f else 16f / 9f   // width / height
        var w = maxWidth
        var h = w / aspect
        if (h > maxHeight) { h = maxHeight; w = h * aspect }
        Box(Modifier.size(w, h).align(Alignment.Center)) {
            PreviewSurfaceView(slotA, viewModel, Modifier.fillMaxSize())
            PreviewGuides(
                rollDeg = state.levelRollDeg,
                showGrid = state.settings.overlayGrid,
                showCrosshair = state.settings.overlayCrosshair,
                showLevel = state.settings.overlayLevel,
                modifier = Modifier.fillMaxSize(),
            )
            PreviewFrame(recording = state.isRecording, corner = 0.dp, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) } }
                    .pointerInput(portrait) {
                        detectTapGestures(
                            onTap = { o -> viewModel.tapFocusPreview(o.x / size.width, o.y / size.height, portrait = portrait) },
                            onLongPress = { viewModel.toggleAeAfLock() },
                        )
                    },
            )
        }
    }
}

/** Floating, draggable mini preview with its own guides, rounded frame, and an expand/swap icon. */
@Composable
private fun PipMini(
    state: CameraUiState,
    viewModel: CameraViewModel,
    slotA: Boolean,
    portrait: Boolean,
    regionW: Dp,
    regionH: Dp,
    modifier: Modifier = Modifier,
) {
    val aspect = if (portrait) 9f / 16f else 16f / 9f
    var miniW = regionW * (if (portrait) 0.30f else 0.42f)
    var miniH = miniW / aspect
    val maxH = regionH * 0.5f
    if (miniH > maxH) { miniH = maxH; miniW = miniH * aspect }

    val density = LocalDensity.current
    val maxDragX = with(density) { (regionW - miniW - 24.dp).toPx() }.coerceAtLeast(0f)
    val maxDragY = with(density) { (regionH - miniH - 24.dp).toPx() }.coerceAtLeast(0f)
    var drag by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier
            .offset { IntOffset(drag.x.roundToInt(), drag.y.roundToInt()) }
            .size(miniW, miniH)
            .pointerInput(maxDragX, maxDragY) {
                detectDragGestures { change, amount ->
                    change.consume()
                    drag = Offset(
                        (drag.x + amount.x).coerceIn(-maxDragX, 0f),
                        (drag.y + amount.y).coerceIn(-maxDragY, 0f),
                    )
                }
            },
    ) {
        PreviewSurfaceView(slotA, viewModel, mediaOverlay = true, modifier = Modifier.fillMaxSize())
        PreviewGuides(
            rollDeg = 0f,
            showGrid = state.settings.overlayGrid,
            showCrosshair = true,
            showLevel = false,
            modifier = Modifier.fillMaxSize(),
        )
        PreviewFrame(recording = state.isRecording, corner = 16.dp, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.align(Alignment.BottomEnd).padding(6.dp)
                .size(28.dp).clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.5f))
                .pointerInput(Unit) { detectTapGestures(onTap = { viewModel.swapPreview() }) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.OpenInFull, "Expand / swap", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/** Split layout: Single stacks 9:16 over 16:9; Front/Back places Back | Front side by side. Centered. */
@Composable
private fun SplitPanels(
    state: CameraUiState,
    viewModel: CameraViewModel,
    frontBack: Boolean,
    regionW: Dp,
    regionH: Dp,
    modifier: Modifier = Modifier,
) {
    val gap = 10.dp
    if (frontBack) {
        var w = (regionW - gap) / 2
        var h = w * 16f / 9f
        if (h > regionH) { h = regionH; w = h * 9f / 16f }
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SplitPanel("Back", slotA = true, portrait = true, w = w, h = h, state = state, viewModel = viewModel)
            SplitPanel("Front", slotA = false, portrait = true, w = w, h = h, state = state, viewModel = viewModel)
        }
    } else {
        val availH = regionH - gap
        var topH = availH * 0.60f
        var topW = topH * 9f / 16f
        if (topW > regionW) { topW = regionW; topH = topW * 16f / 9f }
        var botW = regionW
        var botH = botW * 9f / 16f
        val botMax = availH - topH
        if (botH > botMax) { botH = botMax; botW = botH * 16f / 9f }
        Column(
            modifier,
            verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SplitPanel("9:16", slotA = true, portrait = true, w = topW, h = topH, state = state, viewModel = viewModel)
            SplitPanel("16:9", slotA = false, portrait = false, w = botW, h = botH, state = state, viewModel = viewModel)
        }
    }
}

@Composable
private fun SplitPanel(
    label: String,
    slotA: Boolean,
    portrait: Boolean,
    w: Dp,
    h: Dp,
    state: CameraUiState,
    viewModel: CameraViewModel,
) {
    Box(Modifier.size(w, h)) {
        PreviewSurfaceView(slotA, viewModel, Modifier.fillMaxSize())
        PreviewGuides(
            rollDeg = state.levelRollDeg,
            showGrid = state.settings.overlayGrid,
            showCrosshair = state.settings.overlayCrosshair,
            showLevel = state.settings.overlayLevel && slotA,
            modifier = Modifier.fillMaxSize(),
        )
        PreviewFrame(recording = state.isRecording, corner = 18.dp, modifier = Modifier.fillMaxSize())
        Text(
            label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        if (slotA) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) } }
                    .pointerInput(portrait) {
                        detectTapGestures(
                            onTap = { o -> viewModel.tapFocusPreview(o.x / size.width, o.y / size.height, portrait = portrait) },
                            onLongPress = { viewModel.toggleAeAfLock() },
                        )
                    },
            )
        }
    }
}

/** Yellow AE/AF LOCK badge at the top of the viewfinder (tap-and-hold the preview to toggle). */
@Composable
private fun AeAfLockBadge(modifier: Modifier = Modifier) {
    Text(
        "AE/AF LOCK",
        style = MaterialTheme.typography.labelMedium,
        color = Color.Black,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(WarnAmber)
            .padding(horizontal = 10.dp, vertical = 4.dp),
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
        Text(
            "TwinTake needs the camera and microphone to record your takes. Grant access to start.",
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
    }
}
