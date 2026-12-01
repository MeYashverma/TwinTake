package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twintake.camera.domain.LensMode
import com.twintake.camera.domain.TimeFormat
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TimerStyle

/** Storage estimate, shutter, manual toggle, last-take review, and the lens-mode toggle. */
@Composable
fun BottomControls(
    state: CameraUiState,
    onShutter: () -> Unit,
    onPauseResume: () -> Unit,
    onManual: () -> Unit,
    onLastReview: () -> Unit,
    onLensMode: (LensMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!state.isRecording) {
            Text(
                text = if (state.storageLabel.isNotEmpty()) "${state.storageLabel} left" else "",
                style = HudNumberStyle, color = Muted,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            HudIconButton(
                icon = Icons.Outlined.PhotoLibrary, label = "Review last take",
                onClick = onLastReview, enabled = state.lastTake != null && !state.isRecording,
            )
            ShutterButton(state = state, onClick = onShutter)
            if (state.isRecording && !state.timelapseMode) {
                HudIconButton(
                    icon = if (state.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    label = if (state.isPaused) "Resume" else "Pause", onClick = onPauseResume, active = true,
                )
            } else {
                HudIconButton(
                    icon = Icons.Filled.Tune, label = "Manual controls",
                    onClick = onManual, active = state.manualDrawerOpen, enabled = !state.isRecording,
                )
            }
        }
        if (!state.isRecording) {
            LensModeToggle(state.lensMode, state.formatCaps.concurrentFrontBack, onLensMode)
        }
    }
}

@Composable
private fun ShutterButton(state: CameraUiState, onClick: () -> Unit) {
    val recording = state.isRecording
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .border(4.dp, if (recording) RecordRed else OnCamera, CircleShape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (recording) Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)) else Modifier.size(64.dp).clip(CircleShape))
                .background(RecordRed),
        )
    }
}

@Composable
private fun LensModeToggle(mode: LensMode, concurrentSupported: Boolean, onSelect: (LensMode) -> Unit) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(CameraSurface.copy(alpha = 0.85f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (m in listOf(LensMode.SINGLE, LensMode.FRONT_BACK)) {
            val selected = m == mode
            val enabled = m != LensMode.FRONT_BACK || concurrentSupported
            Text(
                text = m.label,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    !enabled -> Muted.copy(alpha = 0.35f)
                    selected -> OnCamera
                    else -> Muted
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(m) }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }
    }
}

/** Recording timer + audio meter + stop, shown top-center while recording. */
@Composable
fun RecordingStatus(state: CameraUiState, onStop: () -> Unit, modifier: Modifier = Modifier) {
    if (!state.isRecording) return
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(CameraSurface.copy(alpha = 0.9f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (state.isPaused) Muted else RecordRed))
        Text(TimeFormat.timer(state.elapsedSeconds), style = TimerStyle.copy(fontSize = 18.sp), color = OnCamera)
        if (state.settings.audioMeter && !state.timelapseMode) AudioMeter(state.audioLevel)
        if (state.timelapseMode) Text("${state.settings.timelapseSpeed}x", style = HudNumberStyle, color = com.twintake.camera.ui.theme.WarnAmber)
        Icon(
            Icons.Filled.Stop, contentDescription = "Stop recording", tint = RecordRed,
            modifier = Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onStop),
        )
    }
}
