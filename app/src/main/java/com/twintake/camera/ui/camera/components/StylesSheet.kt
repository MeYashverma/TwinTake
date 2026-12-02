package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.PhotographicStyle
import com.twintake.camera.ui.components.GlassPanel
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.WarnAmber

/**
 * Compact iOS-style Photographic Styles tuner (Iteration 18). A small 2D dot pad (x = color/warmth,
 * y = tone) + a thin undertone slider + a compact preset strip, in a tight liquid-glass panel that
 * sits low over the viewfinder without covering it. Live grade applied in GL (preview + recording).
 */
@Composable
fun StylesSheet(
    presetId: String,
    padX: Float,
    padY: Float,
    undertone: Float,
    onPreset: (String) -> Unit,
    onPad: (Float, Float) -> Unit,
    onUndertone: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassPanel(modifier = modifier.fillMaxWidth(), corner = 22.dp, contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    PhotographicStyle.preset(presetId).label.uppercase(),
                    style = MaterialTheme.typography.labelSmall, color = OnCamera, maxLines = 1,
                )
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Close, "Close styles", tint = OnCamera, modifier = Modifier.size(13.dp)) }
            }

            // Compact 2D dot pad.
            Box(
                Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val nx = (change.position.x / size.width) * 2f - 1f
                            val ny = 1f - (change.position.y / size.height) * 2f
                            onPad(nx.coerceIn(-1f, 1f), ny.coerceIn(-1f, 1f))
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                    val cols = 9; val rows = 5
                    for (i in 0 until cols) for (j in 0 until rows) {
                        drawCircle(
                            Color.White.copy(alpha = 0.25f), radius = 1.4.dp.toPx(),
                            center = Offset(size.width * (i + 0.5f) / cols, size.height * (j + 0.5f) / rows),
                        )
                    }
                    val tx = size.width * (padX + 1f) / 2f
                    val ty = size.height * (1f - padY) / 2f
                    drawCircle(Color.White.copy(alpha = 0.25f), radius = 10.dp.toPx(), center = Offset(tx, ty))
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(tx, ty))
                }
            }

            // Thin undertone slider.
            Box(
                Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(11.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            onUndertone(((change.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f))
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                    val x = size.width * (undertone + 1f) / 2f
                    drawRoundRect(WarnAmber.copy(alpha = 0.4f), cornerRadius = CornerRadius(11.dp.toPx()))
                    drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(x, size.height / 2))
                }
            }

            // Compact preset strip.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (p in PhotographicStyle.presets) {
                    val active = p.id == presetId
                    Text(
                        p.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) Color(0xFF101014) else OnCamera,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) WarnAmber else Color.White.copy(alpha = 0.10f))
                            .clickable { onPreset(p.id) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
