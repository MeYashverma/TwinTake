package com.twintake.camera.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.OnCamera

/**
 * Developer-only camera capability diagnostic (P0-E). Shows the real per-camera probe (RAW/HEIC/Ultra HDR
 * support, sensor, exposure/ISO ranges, AF modes, focus, flash, zoom). Never part of the normal camera UI.
 * The same report is saved to the app's external files folder for adb/file-manager access.
 */
@Composable
fun CameraDiagnosticsScreen(reportText: String, onBack: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().background(CameraBlack).statusBarsPadding().navigationBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, tint = OnCamera)
                Text("Camera diagnostics", style = MaterialTheme.typography.titleLarge, color = OnCamera)
            }
            HudIconButton(Icons.Filled.ContentCopy, "Copy report", { clipboard.setText(AnnotatedString(reportText)) }, tint = OnCamera)
        }
        Text(
            "Real probed capabilities for every camera. Unsupported formats are reported honestly, never faked.",
            style = MaterialTheme.typography.labelSmall, color = OnCamera.copy(alpha = 0.6f),
        )
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(OnCamera.copy(alpha = 0.05f))
                .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
        ) {
            Text(reportText, style = MaterialTheme.typography.labelSmall, color = OnCamera, fontFamily = FontFamily.Monospace)
        }
    }
}
