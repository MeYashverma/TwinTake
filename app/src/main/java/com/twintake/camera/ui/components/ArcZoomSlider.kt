package com.twintake.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.ArcZoomMath
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.WarnAmber
import kotlin.math.roundToInt

/**
 * Curved ("3D circular") zoom ruler (Iteration 17, Huawei-style arc). A shallow concave-up tick arc
 * with labelled presets laid out on a log scale; a red indicator rides the arc at the current zoom.
 * Horizontal drag scrubs zoom (right = in), tap a preset label to jump. Pure geometry in ArcZoomMath.
 */
@Composable
fun ArcZoomSlider(
    zoom: Float,
    min: Float,
    max: Float,
    presets: List<Float>,
    onZoom: (Float) -> Unit,
    onPreset: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestZoom by rememberUpdatedState(zoom)
    val latestOnZoom by rememberUpdatedState(onZoom)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                ) { change, drag ->
                    change.consume()
                    val t = ArcZoomMath.zoomToT(latestZoom, min, max) + drag / size.width.toFloat()
                    latestOnZoom(ArcZoomMath.tToZoom(t, min, max))
                }
            },
    ) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val centerY = h * 0.42f
            val sag = h * 0.30f
            // Tick arc.
            for (tick in ArcZoomMath.ticks(48, 6)) {
                val x = (tick.u + 1f) / 2f * w
                val y = ArcZoomMath.arcY(tick.u, centerY, sag)
                val th = if (tick.major) h * 0.20f else h * 0.10f
                drawLine(
                    Muted.copy(alpha = if (tick.major) 0.8f else 0.4f),
                    Offset(x, y - th), Offset(x, y),
                    strokeWidth = if (tick.major) 2f else 1f,
                )
            }
            // Indicator rides the arc at the current zoom.
            val u = ArcZoomMath.tToU(ArcZoomMath.zoomToT(zoom, min, max))
            val x = (u + 1f) / 2f * w
            val y = ArcZoomMath.arcY(u, centerY, sag)
            drawLine(RecordRed, Offset(x, y - h * 0.30f), Offset(x, y + h * 0.10f), strokeWidth = 3.5f, cap = StrokeCap.Round)
            drawCircle(RecordRed, radius = 4.dp.toPx(), center = Offset(x, y - h * 0.30f))
        }
        // Preset labels positioned on the log arc; tap to jump.
        for (p in presets) {
            val u = ArcZoomMath.labelU(p, min, max)
            val x = ((u + 1f) / 2f * w).roundToInt()
            val active = ArcZoomMath.isActive(zoom, p)
            Text(
                formatArcZoom(p),
                style = MaterialTheme.typography.labelSmall,
                color = if (active) WarnAmber else OnCamera.copy(alpha = 0.8f),
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(x - 12, 0) }
                    .pointerInput(p) { detectTapGestures { onPreset(p) } }
                    .padding(horizontal = 2.dp),
            )
        }
    }
}

private fun formatArcZoom(z: Float): String =
    if (z < 1f) String.format("%.1f", z) else if (z == z.toInt().toFloat()) "${z.toInt()}" else String.format("%.1f", z)
