package com.twintake.camera.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.UiOrientation
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera

/**
 * Per-control icon rotation (Iteration 25, P2). Provided once at the camera-screen root from the
 * hysteresis-stabilized device orientation; every HUD glyph reads it and rotates INDIVIDUALLY (the layout
 * itself reflows separately via UiLayout). Default 0° leaves non-camera screens unaffected.
 */
val LocalIconRotation = compositionLocalOf { 0f }

/** Icon-only HUD button with a 48dp target and a spoken label. The glyph rotates with the device (P2). */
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
    // Rotate the glyph the short way round to the device orientation (no whole-UI rotation, no wild spins).
    val target = LocalIconRotation.current
    var continuous by remember { mutableStateOf(target) }
    LaunchedEffect(target) { continuous += UiOrientation.shortestDelta(continuous, target) }
    val angle by animateFloatAsState(continuous, animationSpec = tween(220), label = "iconRotation")
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = null, tint = if (enabled) tint else Muted.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = angle },
        )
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
            .liquidGlass(RoundedCornerShape(50))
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
            .liquidGlass(RoundedCornerShape(12.dp))
            .then(if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = OnCamera)
    }
}
