package com.twintake.camera.ui.camera.components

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.DialSlider
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed

/** Rotary zoom dial + quick preset chips. Pinch-to-zoom is handled on the viewfinder itself. */
@Composable
fun ZoomControls(
    state: CameraUiState,
    onZoom: (Float) -> Unit,
    onPreset: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
        DialSlider(
            label = "Zoom",
            valueLabel = formatZoom(state.zoom),
            progress = state.zoomRange.zoomToDial(state.zoom),
            onProgress = { onZoom(state.zoomRange.dialToZoom(it)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

fun formatZoom(z: Float): String =
    if (z >= 10f) "${z.toInt()}x" else if (z == z.toInt().toFloat()) "${z.toInt()}x" else String.format("%.1fx", z)
