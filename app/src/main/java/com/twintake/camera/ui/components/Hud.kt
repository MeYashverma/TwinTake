package com.twintake.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera

/** Icon-only HUD button with a 48dp target and a spoken label. */
@Composable
fun HudIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color = if (active) OnCamera else Muted,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) CameraSurface else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) tint else Muted.copy(alpha = 0.4f), modifier = Modifier.size(22.dp))
    }
}

/** Compact rounded pill used for the RES/FPS status and the project selector. */
@Composable
fun HudPill(
    text: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(CameraSurface.copy(alpha = 0.85f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text, style = HudNumberStyle, color = OnCamera)
        trailing?.invoke()
    }
}

/** Non-intrusive top banner (thermal / capability fallback). */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, color: Color = com.twintake.camera.ui.theme.WarnAmber, onDismiss: (() -> Unit)? = null) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CameraSurface.copy(alpha = 0.95f))
            .then(if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = OnCamera)
    }
}
