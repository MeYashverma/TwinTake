package com.twintake.camera.ui.camera

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.domain.LensMode
import com.twintake.camera.ui.camera.components.BottomControls
import com.twintake.camera.ui.camera.components.CountdownOverlay
import com.twintake.camera.ui.camera.components.FormatDrawer
import com.twintake.camera.ui.camera.components.FullSensorGuides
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
import com.twintake.camera.ui.theme.LevelGreen
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TwinTakeTheme
import com.twintake.camera.ui.theme.WarnAmber

/**
 * Single Lens: one full-screen viewfinder (the whole upright sensor) with translucent 9:16 / 16:9
 * crop guides, like a native camera app. Front/Back: two upright panels side by side. The compact
 * manual bar keeps the live preview visible while adjusting exposure / WB / ISO / shutter / blur.
 */
@Composable
fun CameraScreen(viewModel: CameraViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val frontBack = state.lensMode == LensMode.FRONT_BACK
    TwinTakeTheme(forceDark = true) {
        Box(Modifier.fillMaxSize().background(CameraBlack)) {
            if (!frontBack) {
                // Full-screen preview behind the HUD.
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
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
                FullSensorGuides(
                    sensorW = state.sensorW, sensorH = state.sensorH,
                    quarterTurns = state.quarterTurns, zoom = state.zoom, rollDeg = state.levelRollDeg,
                    showFraming = state.settings.overlayFraming,
                    showGrid = state.settings.overlayGrid,
                    showCrosshair = state.settings.overlayCrosshair,
                    showLevel = state.settings.overlayLevel,
                    landscapeEnabled = state.resolved.dualFile,
                    modifier = Modifier.fillMaxSize(),
                )
                FullScreenGestures(state, viewModel, Modifier.fillMaxSize())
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
                        androidx.compose.material3.Icon(Icons.Filled.Folder, null, tint = Muted, modifier = Modifier.height(16.dp))
                    })
                    RecordingStatus(state = state, onStop = viewModel::onShutter)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.thermalBanner?.let { Banner(it, color = WarnAmber) }
                    state.formatNotes.forEach { Banner(it, color = WarnAmber, onDismiss = viewModel::dismissFormatNotes) }
                    state.cameraError?.let { Banner(it, color = RecordRed, onDismiss = viewModel::dismissError) }
                    if (state.aeAfLock) Banner("AE/AF locked — long-press to release", color = LevelGreen)
                }

                if (frontBack) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        FrontBackViewfinder(state, viewModel, maxWidth, maxHeight, Modifier.fillMaxSize())
                    }
                } else {
                    // Preview shows through here; keep most of the screen for the live view.
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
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

/** Pinch-to-zoom + tap-to-focus + long-press AE/AF lock over the full-screen viewfinder. */
@Composable
private fun FullScreenGestures(state: CameraUiState, viewModel: CameraViewModel, modifier: Modifier) {
    Box(
        modifier
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) }
            }
            .pointerInput(state.sensorW, state.sensorH) {
                detectTapGestures(
                    onTap = { offset ->
                        // Convert the screen tap to normalized coords within the upright sensor viewport.
                        val aspect = state.sensorH.toFloat() / state.sensorW
                        val surfaceAspect = size.width.toFloat() / size.height
                        val vpW: Float; val vpH: Float; val vpX: Float; val vpY: Float
                        if (surfaceAspect > aspect) {
                            vpH = size.height.toFloat(); vpW = vpH * aspect; vpX = (size.width - vpW) / 2; vpY = 0f
                        } else {
                            vpW = size.width.toFloat(); vpH = vpW / aspect; vpX = 0f; vpY = (size.height - vpH) / 2
                        }
                        val nx = ((offset.x - vpX) / vpW).coerceIn(0f, 1f)
                        val ny = ((offset.y - vpY) / vpH).coerceIn(0f, 1f)
                        viewModel.tapFocusFullScreen(nx, ny)
                    },
                    onLongPress = { viewModel.toggleAeAfLock() },
                )
            },
    )
}

/** Front/Back: two upright 9:16 panels side by side (Back | Front). */
@Composable
private fun FrontBackViewfinder(
    state: CameraUiState,
    viewModel: CameraViewModel,
    availW: Dp,
    availH: Dp,
    modifier: Modifier = Modifier,
) {
    val gap = 10.dp
    var w = (availW - gap) / 2
    var h = w * 16f / 9f
    if (h > availH) { h = availH; w = h * 9f / 16f }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PreviewPanel("Back", Modifier.size(w, h), state, viewModel, viewModel::attachPreviewA, gestures = true)
        PreviewPanel("Front", Modifier.size(w, h), state, viewModel, viewModel::attachPreviewB, gestures = false)
    }
}

@Composable
private fun PreviewPanel(
    label: String,
    modifier: Modifier,
    state: CameraUiState,
    viewModel: CameraViewModel,
    onSurface: (android.view.Surface?) -> Unit,
    gestures: Boolean,
) {
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) { onSurface(holder.surface) }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { onSurface(holder.surface) }
                        override fun surfaceDestroyed(holder: SurfaceHolder) { onSurface(null) }
                    })
                }
            },
        )
        if (gestures) {
            PreviewGuides(
                rollDeg = state.levelRollDeg,
                showGrid = state.settings.overlayGrid,
                showCrosshair = state.settings.overlayCrosshair,
                showLevel = state.settings.overlayLevel,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PreviewFrame(recording = state.isRecording, modifier = Modifier.fillMaxSize())
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        if (gestures) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { offset -> viewModel.tapFocusPreview(offset.x / size.width, offset.y / size.height, portrait = true) },
                            onLongPress = { viewModel.toggleAeAfLock() },
                        )
                    },
            )
        }
    }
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
