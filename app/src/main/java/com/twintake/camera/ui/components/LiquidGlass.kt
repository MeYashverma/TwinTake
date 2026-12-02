package com.twintake.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.theme.OnCamera

/**
 * Liquid-glass design language (Iteration 17, iOS-camera reference). Translucent layered panels and
 * circular glass buttons with a soft top highlight, hairline rim and gentle shadow. Compose has no
 * true backdrop blur on all API levels, so the glass reads via a translucent gradient + rim light
 * rather than sampling the camera behind it — consistent and cheap on every device.
 */

private val GlassRim = Color.White.copy(alpha = 0.28f)
private val GlassHi = Color.White.copy(alpha = 0.20f)
private val GlassLo = Color.White.copy(alpha = 0.05f)
private val GlassBase = Color(0xB3101014)   // translucent near-black so light content reads

/** Translucent glass fill + rim for any shape. */
fun Modifier.liquidGlass(shape: Shape): Modifier = this
    .shadow(elevation = 10.dp, shape = shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
    .clip(shape)
    .background(GlassBase)
    .background(Brush.verticalGradient(listOf(GlassHi, GlassLo)))
    .border(width = 1.dp, brush = Brush.verticalGradient(listOf(GlassRim, Color.White.copy(alpha = 0.08f))), shape = shape)

/** A rounded glass panel container. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    contentPadding: Dp = 14.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .liquidGlass(RoundedCornerShape(corner))
            .padding(contentPadding),
    ) { content() }
}

/** Circular glass icon button with an optional caption below (iOS control-center style). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    size: Dp = 52.dp,
    showLabel: Boolean = true,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(size)
                .shadow(6.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(if (active) Color.White.copy(alpha = 0.85f) else GlassBase)
                .background(Brush.verticalGradient(listOf(GlassHi, GlassLo)))
                .border(1.dp, GlassRim, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, label,
                tint = if (active) Color(0xFF101014) else OnCamera,
                modifier = Modifier.size(size * 0.42f),
            )
        }
        if (showLabel) {
            Text(
                label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = OnCamera.copy(alpha = 0.85f),
                maxLines = 1,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}
