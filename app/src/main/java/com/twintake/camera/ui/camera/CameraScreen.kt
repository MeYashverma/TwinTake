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
 * ContentCam-style dual viewfinder: two live previews, each showing EXACTLY what its file will
 * contain. Single Lens stacks the 9:16 panel above the 16:9 panel; Front/Back shows the two
 * cameras side by side. All framing/zoom/EIS you see is what gets recorded.
 */
@Composable
fun CameraScreen(viewModel: CameraViewModel, onSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TwinTakeTheme(forceDark = true) {
        Box(Modifier.fillMaxSize().background(CameraBlack)) {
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

                // Dual viewfinder fills the space between HUD and controls.
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    DualViewfinder(state, viewModel, maxWidth, maxHeight, Modifier.fillMaxSize())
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

@Composable
private fun DualViewfinder(
    state: CameraUiState,
    viewModel: CameraViewModel,
    availW: Dp,
    availH: Dp,
    modifier: Modifier = Modifier,
) {
    val gap = 10.dp
    val frontBack = state.lensMode == LensMode.FRONT_BACK
    when {
        frontBack -> {
            // Two upright 9:16 panels side by side: Back | Front.
            var w = (availW - gap) / 2
            var h = w * 16f / 9f
            if (h > availH) { h = availH; w = h * 9f / 16f }
            Row(
                modifier,
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreviewPanel("Back", Modifier.size(w, h), state, viewModel, viewModel::attachPreviewA, portrait = true, gestures = true)
                PreviewPanel("Front", Modifier.size(w, h), state, viewModel, viewModel::attachPreviewB, portrait = true, gestures = false)
            }
        }
        state.resolved.dualFile -> {
            // Stacked: 9:16 above 16:9 (ContentCam Single Lens layout).
            val landH = minOf(availW * 0.94f * 9f / 16f, availH * 0.36f)
            val landW = landH * 16f / 9f
            var pH = availH - landH - gap
            var pW = pH * 9f / 16f
            if (pW > availW) { pW = availW; pH = pW * 16f / 9f }
            Column(
                modifier,
                verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PreviewPanel("9:16", Modifier.size(pW, pH), state, viewModel, viewModel::attachPreviewA, portrait = true, gestures = true)
                PreviewPanel("16:9", Modifier.size(landW, landH), state, viewModel, viewModel::attachPreviewB, portrait = false, gestures = true)
            }
        }
        else -> {
            // Landscape output off: one large 9:16 panel.
            var w = availW
            var h = w * 16f / 9f
            if (h > availH) { h = availH; w = h * 9f / 16f }
            Box(modifier, contentAlignment = Alignment.Center) {
                PreviewPanel("9:16", Modifier.size(w, h), state, viewModel, viewModel::attachPreviewA, portrait = true, gestures = true)
            }
        }
    }
}

@Composable
private fun PreviewPanel(
    label: String,
    modifier: Modifier,
    state: CameraUiState,
    viewModel: CameraViewModel,
    onSurface: (android.view.Surface?) -> Unit,
    portrait: Boolean,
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
                    .pointerInput(portrait) {
                        detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) viewModel.pinchZoom(zoom) }
                    }
                    .pointerInput(portrait) {
                        detectTapGestures(
                            onTap = { offset -> viewModel.tapFocusPreview(offset.x / size.width, offset.y / size.height, portrait) },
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
