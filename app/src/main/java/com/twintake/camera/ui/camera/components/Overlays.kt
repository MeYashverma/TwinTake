package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.EisMath
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.LevelGreen
import com.twintake.camera.ui.theme.RecordRed

/**
 * Guides for ONE preview panel (each panel already shows exactly its output framing).
 * Drawn in Compose above the SurfaceView — never into encoder surfaces, so guides are
 * never burned into saved files.
 */
@Composable
fun PreviewGuides(
    rollDeg: Float,
    showGrid: Boolean,
    showCrosshair: Boolean,
    showLevel: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (showGrid) {
            val c = Color.White.copy(alpha = 0.20f)
            for (i in 1..2) {
                val x = size.width * i / 3
                val y = size.height * i / 3
                drawLine(c, Offset(x, 0f), Offset(x, size.height), 1f)
                drawLine(c, Offset(0f, y), Offset(size.width, y), 1f)
            }
        }
        if (showCrosshair) {
            val cx = size.width / 2
            val cy = size.height / 2
            val c = Color.White.copy(alpha = 0.7f)
            drawLine(c, Offset(cx - 16, cy), Offset(cx + 16, cy), 2f)
            drawLine(c, Offset(cx, cy - 16), Offset(cx, cy + 16), 2f)
        }
        if (showLevel) {
            val cx = size.width / 2
            val cy = size.height / 2
            val level = EisMath.isLevel(rollDeg)
            val c = if (level) LevelGreen else Color.White.copy(alpha = 0.75f)
            val half = size.minDimension * 0.16f
            rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) {
                drawLine(c, Offset(cx - half, cy), Offset(cx + half, cy), 3f)
                drawCircle(c, radius = 4f, center = Offset(cx, cy))
            }
        }
    }
}

/**
 * Rounded-corner frame for a SurfaceView panel. SurfaceView punches a hole in the window, so
 * Compose clip() cannot round its corners; instead we paint the four corner slivers with the
 * screen background and stroke a hairline border. Recording turns the border red.
 */
@Composable
fun PreviewFrame(
    recording: Boolean,
    corner: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val r = corner.toPx()
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
        }
        drawPath(path, CameraBlack)
        drawRoundRect(
            color = if (recording) RecordRed else Color.White.copy(alpha = 0.14f),
            size = Size(size.width, size.height),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = if (recording) 3f else 1.5f),
        )
    }
}
