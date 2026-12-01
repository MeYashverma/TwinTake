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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.FormatSelection
import com.twintake.camera.domain.Resolution
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.CameraSurfaceHigh
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed

/** Expandable top drawer: independent Portrait / Landscape resolution + shared frame rate. */
@Composable
fun FormatDrawer(
    state: CameraUiState,
    onPortrait: (Resolution) -> Unit,
    onLandscape: (Resolution?) -> Unit,
    onFps: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = state.formatDrawerOpen) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CameraSurface.copy(alpha = 0.96f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val disabled = state.disabledOptions
            val fourKDisabled = disabled.containsKey("4k")
            FormatRow("Portrait") {
                Segmented(
                    options = listOf("HD" to Resolution.HD, "4K" to Resolution.UHD4K),
                    selected = state.request.portrait,
                    enabledFor = { it != Resolution.UHD4K || !fourKDisabled },
                    onSelect = onPortrait,
                )
            }
            FormatRow("Landscape") {
                Segmented(
                    options = listOf("HD" to Resolution.HD, "4K" to Resolution.UHD4K, "Off" to null),
                    selected = state.request.landscape,
                    enabledFor = { it != Resolution.UHD4K || !fourKDisabled },
                    onSelect = onLandscape,
                )
            }
            FormatRow("Frame rate") {
                Segmented(
                    options = FormatSelection.FPS_OPTIONS.map { "${it}" to it },
                    selected = state.request.fps,
                    enabledFor = { fps ->
                        if (fps != 60) true
                        else !disabled.containsKey("hd60") || !disabled.containsKey("4k60")
                    },
                    onSelect = onFps,
                )
            }
            val reason = disabled["4k"] ?: disabled["frontback"]
            if (reason != null) {
                Text(reason, style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }
}

@Composable
private fun FormatRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OnCamera)
        content()
    }
}

@Composable
private fun <T> Segmented(
    options: List<Pair<String, T>>,
    selected: T,
    enabledFor: (T) -> Boolean,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(CameraSurfaceHigh).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((label, value) in options) {
            val isSelected = value == selected
            val enabled = enabledFor(value)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    !enabled -> Muted.copy(alpha = 0.35f)
                    isSelected -> OnCamera
                    else -> Muted
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) RecordRed.copy(alpha = 0.9f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}
