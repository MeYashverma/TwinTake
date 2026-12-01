package com.twintake.camera.ui.camera

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.ui.camera.components.Banner
import com.twintake.camera.ui.camera.components.BottomControls
import com.twintake.camera.ui.camera.components.CountdownOverlay
import com.twintake.camera.ui.camera.components.FormatDrawer
import com.twintake.camera.ui.camera.components.ManualDrawer
import com.twintake.camera.ui.camera.components.ProjectSheet
import com.twintake.camera.ui.camera.components.RecordingStatus
import com.twintake.camera.ui.camera.components.TeleprompterOverlay
import com.twintake.camera.ui.camera.components.TeleprompterSheet
import com.twintake.camera.ui.camera.components.TopBar
import com.twintake.camera.ui.camera.components.ViewfinderOverlays
import com.twintake.camera.ui.camera.components.ZoomControls
import com.twintake.camera.ui.components.HudPill
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TwinTakeTheme
import com.twintake.camera.ui.theme.WarnAmber

@Composable
fun CameraScreen(viewModel: CameraViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TwinTakeTheme(forceDark = true) {
        Box(Modifier.fillMaxSize().background(CameraBlack)) {
            // Viewfinder preview surface (GL draws the sensor feed here).
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) { viewModel.attachPreview(holder.surface) }
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { viewModel.attachPreview(holder.surface) }
                            override fun surfaceDestroyed(holder: SurfaceHolder) { viewModel.attachPreview(null) }
                        })
                    }
                },
            )
            // Gestures: pinch to zoom, tap to focus, long-press to lock AE/AF.
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { offset -> viewModel.tapFocus(offset.x / size.width, offset.y / size.height) },
                            onLongPress = { viewModel.toggleAeAfLock() },
                        )
                    },
            )
            ViewfinderOverlays(
                sensorW = state.sensorW, sensorH = state.sensorH,
                quarterTurns = state.quarterTurns,
                zoom = state.zoom, rollDeg = state.levelRollDeg,
                showGrid = state.settings.overlayGrid,
                showCrosshair = state.settings.overlayCrosshair,
                showLevel = state.settings.overlayLevel,
                showTracker = state.showPipTracker,
                trackerFraction = 1f / state.zoom.coerceAtLeast(1f),
                landscapeEnabled = state.resolved.dualFile,
                modifier = Modifier.fillMaxSize(),
            )

            if (state.teleprompterOn) {
                TeleprompterOverlay(
                    text = state.settings.teleprompterText, speed = state.settings.teleprompterSpeed,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 96.dp, start = 16.dp, end = 16.dp),
                )
            }

            // HUD column.
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TopBar(
                    state = state,
                    onFormatDrawer = viewModel::toggleFormatDrawer,
                    onFlash = viewModel::toggleTorch,
                    onTeleprompter = { if (state.teleprompterOn) viewModel.toggleTeleprompter() else viewModel.toggleTeleprompterSheet() },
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
                        androidx.compose.material3.Icon(Icons.Filled.Folder, null, tint = com.twintake.camera.ui.theme.Muted, modifier = Modifier.height(16.dp))
                    })
                    RecordingStatus(state = state, onStop = viewModel::onShutter)
                }
                // Banners.
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.thermalBanner?.let { Banner(it, color = WarnAmber) }
                    state.formatNotes.forEach { Banner(it, color = WarnAmber, onDismiss = viewModel::dismissFormatNotes) }
                    state.cameraError?.let { Banner(it, color = RecordRed, onDismiss = viewModel::dismissError) }
                    if (state.aeAfLock) Banner("AE/AF locked — long-press to release", color = com.twintake.camera.ui.theme.LevelGreen)
                }
                Spacer(Modifier.weight(1f))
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

            state.countdown?.let { CountdownOverlay(it) }

            if (!state.hasPermission) {
                PermissionRationale(Modifier.align(Alignment.Center))
            }
        }

        if (state.projectSheetOpen) ProjectSheet(state, viewModel::selectProject, viewModel::createProject, viewModel::toggleProjectSheet)
        if (state.teleprompterSheetOpen) TeleprompterSheet(state, viewModel::saveTeleprompter, viewModel::toggleTeleprompterSheet)
    }
}

@Composable
private fun PermissionRationale(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.Text("Camera & microphone access", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = com.twintake.camera.ui.theme.OnCamera)
        androidx.compose.material3.Text(
            "TwinTake needs the camera and microphone to record your takes. Grant access to start.",
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = com.twintake.camera.ui.theme.Muted,
        )
    }
}
