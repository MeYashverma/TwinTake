package com.twintake.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
 * Curved ("3D circular") zoom ruler (Iteration 18). The tick RING moves along a fixed concave-up arc
 * under a FIXED centre indicator (the physical-dial feel the user asked for), with haptic ticks as
 * major divisions cross the centre. Dragging moves the ring with the finger (drag left = zoom in).
 * Pure geometry in ArcZoomMath; the canvas only draws what it returns.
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
    val t = ArcZoomMath.zoomToT(zoom, min, max)

    // Haptic tick whenever a major division crosses the fixed centre (covers drag, presets, pinch).
    val majors = 24
    val centerMajor = (t * majors).roundToInt()
    var lastMajor by remember { mutableStateOf(centerMajor) }
    LaunchedEffect(centerMajor) {
        if (centerMajor != lastMajor) {
            lastMajor = centerMajor
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, drag ->
                    change.consume()
                    val ppT = size.width * 1.5f
                    // Ring follows the finger: dragging right shifts the ring right -> lower zoom.
                    val nt = ArcZoomMath.zoomToT(latestZoom, min, max) - drag / ppT
                    latestOnZoom(ArcZoomMath.tToZoom(nt, min, max))
                }
            },
    ) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val centerY = h * 0.40f
            val sag = h * 0.30f
            val ppT = w * 1.5f
            // Moving tick ring: tick at param tt sits at x = centre + (tt - t)*ppT.
            val minor = 72
            for (i in 0..minor) {
                val tt = i.toFloat() / minor
                val x = w / 2f + (tt - t) * ppT
                if (x < -8f || x > w + 8f) continue
                val u = (x / w) * 2f - 1f
                val y = ArcZoomMath.arcY(u, centerY, sag)
                val major = i % 6 == 0
                val th = if (major) h * 0.22f else h * 0.11f
                drawLine(
                    Muted.copy(alpha = if (major) 0.85f else 0.4f),
                    Offset(x, y - th), Offset(x, y),
                    strokeWidth = if (major) 2f else 1f,
                )
            }
            // Fixed centre indicator (does not move; the ring scrolls beneath it).
            val cy = ArcZoomMath.arcY(0f, centerY, sag)
            drawLine(RecordRed, Offset(w / 2f, cy - h * 0.34f), Offset(w / 2f, cy + h * 0.10f), strokeWidth = 3.5f, cap = StrokeCap.Round)
            drawCircle(RecordRed, radius = 4.dp.toPx(), center = Offset(w / 2f, cy - h * 0.34f))
        }
        // Preset labels ride the moving ring; tap to jump.
        for (p in presets) {
            val tt = ArcZoomMath.zoomToT(p, min, max)
            val x = (w / 2f + (tt - t) * (w * 1.5f)).roundToInt()
            if (x < 0 || x > w.toInt()) continue
            val active = ArcZoomMath.isActive(zoom, p)
            Text(
                formatArcZoom(p),
                style = MaterialTheme.typography.labelSmall,
                color = if (active) WarnAmber else OnCamera.copy(alpha = 0.8f),
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(x - 10, 0) }
                    .pointerInput(p) { detectTapGestures { onPreset(p) } },
            )
        }
    }
}

private fun formatArcZoom(z: Float): String =
    if (z < 1f) String.format("%.1f", z) else if (z == z.toInt().toFloat()) "${z.toInt()}" else String.format("%.1f", z)
