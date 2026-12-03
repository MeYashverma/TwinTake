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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.EnhanceMode
import com.twintake.camera.domain.PhotoCropGeometry
import com.twintake.camera.domain.PhotoFormat
import com.twintake.camera.domain.PhotoResolution
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.CameraSurfaceHigh
import com.twintake.camera.ui.theme.LevelGreen
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera

/**
 * Expandable PHOTO settings: resolution (real dims + MP), format (JPEG/HEIC/Ultra HDR, gated with
 * reasons), and save/keep-original toggles. Unsupported options are disabled with a plain-language
 * explanation — never a fake capability. RAW/Ultra HDR are gated off until their pipelines ship.
 */
@Composable
fun PhotoSettingsDrawer(
    state: CameraUiState,
    onResolution: (PhotoResolution) -> Unit,
    onFormat: (PhotoFormat) -> Unit,
    onRaw: (Boolean) -> Unit,
    onSaveToGallery: (Boolean) -> Unit,
    onKeepOriginal: (Boolean) -> Unit,
    onEnhance: (EnhanceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = state.photo.settingsOpen) {
        val ps = state.photo.settings
        val disabled = state.photo.disabledOptions
        Column(
            modifier = modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Photo settings", style = MaterialTheme.typography.titleSmall, color = OnCamera)

            // Resolution: real advertised sizes, labeled by tier.
            SettingRow("Resolution") {
                PhotoSegmented(
                    options = PhotoResolution.entries.map { it.label to it },
                    selected = ps.resolution,
                    enabledFor = { true },
                    onSelect = onResolution,
                )
            }
            val selectedSize = state.photo.resolutionChoices.firstOrNull { it.first == ps.resolution }?.second
            if (selectedSize != null) {
                Text(
                    "Capture ${PhotoCropGeometry.sizeLabel(selectedSize.width, selectedSize.height)}",
                    style = MaterialTheme.typography.labelSmall, color = Muted,
                )
            }

            // Format: each option's label + enabled state comes from the real per-format probe (P0).
            // HEIC shows "HEIF (software)" when there is no native stream but a genuine HEVC encoder.
            val opts = state.photo.formatOptions
            SettingRow("Format") {
                PhotoSegmented(
                    options = listOf(
                        (opts.firstOrNull { it.format == PhotoFormat.JPEG }?.label ?: "JPEG") to PhotoFormat.JPEG,
                        (opts.firstOrNull { it.format == PhotoFormat.HEIC }?.label ?: "HEIC") to PhotoFormat.HEIC,
                        "Ultra HDR" to PhotoFormat.ULTRA_HDR,
                    ),
                    selected = ps.format,
                    enabledFor = { f ->
                        when (f) {
                            PhotoFormat.HEIC -> !disabled.containsKey("heic")
                            PhotoFormat.ULTRA_HDR -> !disabled.containsKey("ultrahdr")
                            else -> true
                        }
                    },
                    onSelect = onFormat,
                )
            }
            // Per-format reasons, independent (a RAW failure never disables HEIC/Ultra HDR).
            opts.firstOrNull { it.format == PhotoFormat.HEIC }?.reason?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
            opts.firstOrNull { it.format == PhotoFormat.ULTRA_HDR }?.reason?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }

            // RAW / DNG: a real toggle when the camera supports it; otherwise the honest reason.
            if (state.photo.rawAvailable) {
                ToggleRow("RAW (DNG)", ps.rawEnabled, onRaw)
                Text("Saves a genuine sensor RAW DNG alongside the photo.", style = MaterialTheme.typography.labelSmall, color = Muted)
            } else {
                disabled["raw"]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
            }

            ToggleRow("Save to gallery", ps.saveToGallery, onSaveToGallery)
            ToggleRow("Keep original when styled", ps.keepOriginal, onKeepOriginal)

            // Multi-frame zoom enhancement (Iteration 25). Honest: recovers measured subpixel detail from a
            // short burst at high zoom; never invents texture. The full-resolution original is always kept.
            SettingRow("Enhance zoom") {
                PhotoSegmented(
                    options = EnhanceMode.entries.map { it.label to it },
                    selected = ps.enhance,
                    enabledFor = { true },
                    onSelect = onEnhance,
                )
            }
            Text(
                when (ps.enhance) {
                    EnhanceMode.OFF -> "Single-frame capture. No extra processing."
                    EnhanceMode.AUTO -> "At high zoom, merges a short burst to recover real detail and cut noise. Keeps the original. Skips moving scenes."
                    EnhanceMode.ENHANCED -> "Always merges a burst when zoomed in. Best for static subjects; keeps the original. Moving subjects may be skipped."
                },
                style = MaterialTheme.typography.labelSmall, color = Muted,
            )

            state.photo.photoNotes.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
        }
    }
}

@Composable
private fun SettingRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OnCamera)
        content()
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OnCamera)
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = OnCamera, checkedTrackColor = LevelGreen.copy(alpha = 0.6f)),
        )
    }
}

@Composable
private fun <T> PhotoSegmented(options: List<Pair<String, T>>, selected: T, enabledFor: (T) -> Boolean, onSelect: (T) -> Unit) {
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
                color = when { !enabled -> Muted.copy(alpha = 0.35f); isSelected -> OnCamera; else -> Muted },
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
