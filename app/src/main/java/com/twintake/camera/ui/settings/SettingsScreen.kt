package com.twintake.camera.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.data.AppSettings
import com.twintake.camera.domain.StabilizationMode
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.TwinTakeTheme

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onDiagnostics: () -> Unit = {}) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    TwinTakeTheme(themeMode = settings.theme) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, tint = MaterialTheme.colorScheme.onBackground)
                Text("Settings", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            }
            Section("Recording")
            SwitchRow("Auto-show review after recording", settings.autoShowReview) { v -> viewModel.update { it.copy(autoShowReview = v) } }
            SwitchRow("Save to Gallery", settings.saveToGallery) { v -> viewModel.update { it.copy(saveToGallery = v) } }
            SwitchRow("Ultra stabilisation (stronger gyro EIS)", settings.ultraStabilization) { v -> viewModel.update { it.copy(ultraStabilization = v) } }
            SwitchRow("Software gyro EIS (extra; off = hardware only)", settings.softwareEis) { v -> viewModel.update { it.copy(softwareEis = v) } }
            SwitchRow("Audio level meter", settings.audioMeter) { v -> viewModel.update { it.copy(audioMeter = v) } }
            SwitchRow("Mirror front camera", settings.mirrorFront) { v -> viewModel.update { it.copy(mirrorFront = v) } }
            SwitchRow("Keep manual controls between sessions", settings.keepManualControls) { v -> viewModel.update { it.copy(keepManualControls = v) } }
            SwitchRow("Date & time in filenames", settings.dateTimeInFilenames) { v -> viewModel.update { it.copy(dateTimeInFilenames = v) } }

            Section("Stabilisation")
            SelectorRow(StabilizationMode.entries.toList(), settings.stabilizationMode, { it.label }) { v -> viewModel.update { it.copy(stabilizationMode = v) } }
            Text(
                "Off: hardware only. Standard: everyday shake reduction with small-angle horizon leveling. " +
                    "Horizon Lock: keeps the horizon level through a full 360° rotation by counter-rotating a " +
                    "crop inside the whole-sensor frame — it zooms in more as you tilt (the pro trade-off).",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow("Zoom-lock stabilisation (50x+)", settings.zoomLock) { v -> viewModel.update { it.copy(zoomLock = v) } }

            Section("Viewfinder overlays")
            SwitchRow("Grid (3x3)", settings.overlayGrid) { v -> viewModel.update { it.copy(overlayGrid = v) } }
            SwitchRow("Crosshair (+)", settings.overlayCrosshair) { v -> viewModel.update { it.copy(overlayCrosshair = v) } }
            SwitchRow("Level line", settings.overlayLevel) { v -> viewModel.update { it.copy(overlayLevel = v) } }
            SwitchRow("Framing guides (9:16 / 16:9)", settings.overlayFraming) { v -> viewModel.update { it.copy(overlayFraming = v) } }

            Section("Preview & video rotation")
            SelectorRow(listOf(0, 90, 180, 270), settings.rotationOffset, { if (it == 0) "Auto" else "+${it}°" }) { v -> viewModel.update { it.copy(rotationOffset = v) } }
            Text(
                "If the viewfinder or saved videos look sideways on your phone, pick the offset that makes them upright. Applies to both preview and recordings.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Section("Timelapse speed")
            SelectorRow(listOf(10, 30, 60, 120, 300), settings.timelapseSpeed, { "${it}x" }) { v -> viewModel.update { it.copy(timelapseSpeed = v) } }

            Section("Countdown timer")
            SelectorRow(listOf(0, 3, 10), settings.countdownSeconds, { if (it == 0) "Off" else "${it}s" }) { v -> viewModel.update { it.copy(countdownSeconds = v) } }

            Section("Theme")
            SelectorRow(listOf("system", "light", "dark"), settings.theme, { it.replaceFirstChar(Char::uppercase) }) { v -> viewModel.update { it.copy(theme = v) } }
            Text("Camera and review screens stay dark for a clear viewfinder.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Section("Developer")
            Text(
                "Camera diagnostics",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDiagnostics).padding(vertical = 12.dp, horizontal = 4.dp),
            )
            Text(
                "Per-camera hardware capabilities (RAW / HEIC / Ultra HDR, sensor, exposure, focus). Also saved to the app's files folder as camera-diagnostic.txt.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, style = MaterialTheme.typography.labelMedium, color = RecordRed,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onChange(!checked) }.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> SelectorRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (option in options) {
            val isSelected = option == selected
            Text(
                label(option), style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (isSelected) RecordRed else Color.Transparent)
                    .clickable { onSelect(option) }.padding(vertical = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
