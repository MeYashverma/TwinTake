package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import com.twintake.camera.ui.components.liquidGlass
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.LensMode
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.components.HudPill
import com.twintake.camera.ui.theme.WarnAmber

@Composable
fun TopBar(
    state: CameraUiState,
    onFormatDrawer: () -> Unit,
    onFlash: () -> Unit,
    onTeleprompter: () -> Unit,
    onTimelapse: () -> Unit,
    onFlip: () -> Unit,
    onSettings: () -> Unit,
    onStyles: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val res = state.resolved
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Compact icon/badge status (Iteration 18): small resolution + fps badges instead of one wide
        // pill, freeing horizontal space. Tapping either opens the format drawer.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clickable(onClick = onFormatDrawer),
        ) {
            StatusBadge(text = res.portrait.label, accent = true)
            StatusBadge(text = "${res.fps}", suffix = "fps")
            androidx.compose.material3.Icon(
                Icons.Filled.KeyboardArrowDown, null,
                tint = com.twintake.camera.ui.theme.Muted, modifier = Modifier.size(14.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            HudIconButton(
                icon = if (state.torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                label = if (state.torchOn) "Flash on" else "Flash off",
                onClick = onFlash, active = state.torchOn, tint = if (state.torchOn) WarnAmber else com.twintake.camera.ui.theme.Muted,
                enabled = !state.facingFront,
            )
            HudIconButton(
                icon = if (state.teleprompterOn) Icons.Filled.Article else Icons.Outlined.Article,
                label = "Teleprompter", onClick = onTeleprompter, active = state.teleprompterOn,
            )
            HudIconButton(
                icon = if (state.timelapseMode) Icons.Filled.Timelapse else Icons.Outlined.Timelapse,
                label = "Timelapse", onClick = onTimelapse, active = state.timelapseMode, tint = if (state.timelapseMode) WarnAmber else com.twintake.camera.ui.theme.Muted,
            )
            HudIconButton(
                icon = Icons.Filled.Cameraswitch, label = "Flip camera", onClick = onFlip,
                enabled = state.lensMode != LensMode.FRONT_BACK && !state.isRecording,
            )
            HudIconButton(
                icon = Icons.Filled.Palette, label = "Photographic Styles", onClick = onStyles,
                active = state.stylesOpen || state.stylePresetId != "standard",
                tint = if (state.stylePresetId != "standard") WarnAmber else com.twintake.camera.ui.theme.Muted,
            )
            HudIconButton(icon = Icons.Filled.Settings, label = "Settings", onClick = onSettings)
        }
    }
}

/** Small glass status badge (resolution / fps) — compact icon-indicator style (Iteration 18). */
@Composable
private fun StatusBadge(text: String, suffix: String? = null, accent: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .liquidGlass(RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        androidx.compose.material3.Text(
            text, style = com.twintake.camera.ui.theme.HudNumberStyle,
            color = if (accent) WarnAmber else com.twintake.camera.ui.theme.OnCamera, maxLines = 1,
        )
        if (suffix != null) {
            androidx.compose.material3.Text(
                suffix, style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = com.twintake.camera.ui.theme.Muted, maxLines = 1,
            )
        }
    }
}
