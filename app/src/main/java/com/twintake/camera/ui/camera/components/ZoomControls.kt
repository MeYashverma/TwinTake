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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.ArcZoomSlider
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.WarnAmber

/**
 * Zoom UI (Iteration 17, Samsung/Huawei reference): a liquid-glass current-zoom pill, a glass preset
 * pill row, and the curved "3D" arc ruler for fine scrubbing. The arc is always available (it is the
 * primary fine control); presets jump. Storage estimate sits above when not recording.
 */
@Composable
fun ZoomBar(
    state: CameraUiState,
    onZoom: (Float) -> Unit,
    onPreset: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.isRecording && state.storageLabel.isNotEmpty()) {
            Text(
                text = "${state.storageLabel} left",
                style = HudNumberStyle, color = Muted, maxLines = 1, softWrap = false,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        // Current-zoom glass pill (e.g. "30.0x").
        Text(
            text = String.format("%.1fx", state.zoom),
            style = HudNumberStyle, color = WarnAmber, maxLines = 1,
            modifier = Modifier
                .liquidGlass(RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
        // Curved arc ruler (fine scrub). Presets live in the pill row below, so no on-arc labels.
        ArcZoomSlider(
            zoom = state.zoom, min = state.zoomRange.min, max = state.zoomRange.max,
            presets = emptyList(), onZoom = onZoom, onPreset = onPreset,
            modifier = Modifier.fillMaxWidth(),
        )
        // Glass preset pill row.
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
                    color = if (active) Color(0xFF101014) else OnCamera,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) WarnAmber else Color.White.copy(alpha = 0.10f))
                        .clickable { onPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

fun formatZoom(z: Float): String =
    if (z >= 10f) "${z.toInt()}x" else if (z == z.toInt().toFloat()) "${z.toInt()}x" else String.format("%.1fx", z)
