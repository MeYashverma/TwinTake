package com.twintake.camera.ui.camera.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.DialSlider
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import kotlinx.coroutines.delay

/**
 * Compact zoom bar: the remaining-recording-time estimate sits cleanly ABOVE the preset pill row
 * (1x/2x/5x/10x/30x/100x), with proper spacing so it never overlaps the ruler ticks. The fine tick
 * ruler is hidden by default and auto-shows only while the user is actively changing zoom (pinch,
 * preset, or scrubbing the dial), then auto-hides 2 seconds after the last change.
 */
@Composable
fun ZoomBar(
    state: CameraUiState,
    onZoom: (Float) -> Unit,
    onPreset: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var rulerVisible by remember { mutableStateOf(false) }
    var initialized by remember { mutableStateOf(false) }
    // Any zoom change reveals the ruler and (re)starts a 2s hide timer; continuous scrubbing keeps it
    // visible because each change cancels the previous timer. Skip the very first composition so the
    // bar is compact on launch.
    LaunchedEffect(state.zoom) {
        if (!initialized) { initialized = true; return@LaunchedEffect }
        rulerVisible = true
        delay(2000)
        rulerVisible = false
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.isRecording && state.storageLabel.isNotEmpty()) {
            // Sits cleanly ABOVE the pill row with 8dp vertical padding; single line so it can never
            // wrap down into the zoom buttons or the ruler.
            Text(
                text = "${state.storageLabel} left",
                style = HudNumberStyle,
                color = Muted,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (preset in state.zoomPresets) {
                val active = kotlin.math.abs(state.zoom - preset) < 0.15f
                Text(
                    text = formatZoom(preset),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) OnCamera else Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) RecordRed.copy(alpha = 0.85f) else CameraSurface.copy(alpha = 0.8f))
                        .clickable { onPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        AnimatedVisibility(visible = rulerVisible) {
            DialSlider(
                label = "Zoom",
                valueLabel = formatZoom(state.zoom),
                progress = state.zoomRange.zoomToDial(state.zoom),
                onProgress = { onZoom(state.zoomRange.dialToZoom(it)) },
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}

fun formatZoom(z: Float): String =
    if (z >= 10f) "${z.toInt()}x" else if (z == z.toInt().toFloat()) "${z.toInt()}x" else String.format("%.1fx", z)
