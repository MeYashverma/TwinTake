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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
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
import com.twintake.camera.ui.camera.PreviewLayout
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TimerStyle

/**
 * Shutter row + lens-mode toggle. The Layout Switcher sits immediately right of the Record button,
 * between Record and the Projects/library icon, and toggles PiP <-> Split in both camera modes.
 * The remaining-recording-time estimate floats just above the row.
 */
@Composable
fun BottomControls(
    state: CameraUiState,
    onShutter: () -> Unit,
    onPauseResume: () -> Unit,
    onManual: () -> Unit,
    onLastReview: () -> Unit,
    onLensMode: (LensMode) -> Unit,
    onToggleLayout: () -> Unit,
    onCycleAspect: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: manual controls (idle) or pause/resume (recording).
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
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
            ShutterButton(state = state, onClick = onShutter)
            // Right: Layout Switcher (right of Record) then Projects/library icon.
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                HudIconButton(
                    icon = if (state.layout == PreviewLayout.PIP) Icons.Filled.Splitscreen else Icons.Filled.PictureInPictureAlt,
                    label = if (state.layout == PreviewLayout.PIP) "Switch to split screen" else "Switch to picture-in-picture",
                    onClick = onToggleLayout, active = state.layout == PreviewLayout.SPLIT,
                )
                HudIconButton(
                    icon = Icons.Outlined.VideoLibrary, label = "Projects / last take",
                    onClick = onLastReview, enabled = state.lastTake != null && !state.isRecording,
                )
            }
        }
        if (!state.isRecording) {
            LensModeToggle(state.lensMode, state.formatCaps.concurrentFrontBack, onLensMode)
            // Front/Back independent preview aspect assignment (P9). Preview-only; files keep their format.
            if (state.lensMode == LensMode.FRONT_BACK) {
                Row(
                    modifier = Modifier
                        .liquidGlass(RoundedCornerShape(50))
                        .clickable(onClick = onCycleAspect)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.AspectRatio, null, tint = Muted, modifier = Modifier.size(15.dp))
                    Text(state.frontBackAspect.label, style = MaterialTheme.typography.labelMedium, color = OnCamera)
                }
            }
        }
    }
}

/** Video record/stop shutter. Reused by the landscape right rail at a space-adaptive [sizeDp] (P4). */
@Composable
fun ShutterButton(state: CameraUiState, onClick: () -> Unit, sizeDp: Int = 84) {
    val recording = state.isRecording
    val inner = (sizeDp * 0.76f).toInt()
    val stop = (sizeDp * 0.40f).toInt()
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(4.dp, if (recording) RecordRed else OnCamera, CircleShape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (recording) Modifier.size(stop.dp).clip(RoundedCornerShape(8.dp)) else Modifier.size(inner.dp).clip(CircleShape))
                .background(RecordRed),
        )
    }
}

@Composable
private fun LensModeToggle(mode: LensMode, concurrentSupported: Boolean, onSelect: (LensMode) -> Unit) {
    Row(
        modifier = Modifier.liquidGlass(RoundedCornerShape(50)).padding(3.dp),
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
            .liquidGlass(RoundedCornerShape(50))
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
