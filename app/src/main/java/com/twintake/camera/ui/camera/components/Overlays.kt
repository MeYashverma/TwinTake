package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.twintake.camera.domain.EisMath
import com.twintake.camera.ui.theme.GuideWhite
import com.twintake.camera.ui.theme.LevelGreen

/**
 * Viewfinder guides drawn in Compose above the preview — never into the encoder surfaces, so they
 * are never burned into saved files. The viewport math mirrors RenderThread.fitViewport so the
 * framing guides line up with the letterboxed sensor preview.
 */
@Composable
fun ViewfinderOverlays(
    sensorW: Int,
    sensorH: Int,
    quarterTurns: Int,
    zoom: Float,
    rollDeg: Float,
    showGrid: Boolean,
    showCrosshair: Boolean,
    showLevel: Boolean,
    showTracker: Boolean,
    trackerFraction: Float,
    landscapeEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val aspect = sensorH.toFloat() / sensorW   // upright preview aspect (w/h)
        val surfaceAspect = size.width / size.height
        val vpW: Float
        val vpH: Float
        val vpX: Float
        val vpY: Float
        if (surfaceAspect > aspect) {
            vpH = size.height; vpW = vpH * aspect; vpX = (size.width - vpW) / 2; vpY = 0f
        } else {
            vpW = size.width; vpH = vpW / aspect; vpX = 0f; vpY = (size.height - vpH) / 2
        }
        val guideAlpha = (1f - ((zoom - 1f) / 2f)).coerceIn(0f, 1f)
        val sideways = quarterTurns % 2 == 1

        if (guideAlpha > 0.02f) {
            // Portrait guide: full height, 9:16 width (swapped when held sideways).
            val (pw, ph) = if (!sideways) (vpH * 9f / 16f) to vpH else vpW to (vpW * 9f / 16f)
            val px = vpX + (vpW - pw) / 2
            val py = vpY + (vpH - ph) / 2
            drawRect(
                color = GuideWhite.copy(alpha = 0.45f * guideAlpha),
                topLeft = Offset(px, py), size = Size(pw, ph),
                style = Stroke(width = 2f),
            )
            if (landscapeEnabled) {
                val (lw, lh) = if (!sideways) vpW to (vpW * 9f / 16f) else (vpH * 9f / 16f) to vpH
                val lx = vpX + (vpW - lw) / 2
                val ly = vpY + (vpH - lh) / 2
                drawRect(
                    color = GuideWhite.copy(alpha = 0.30f * guideAlpha),
                    topLeft = Offset(lx, ly), size = Size(lw, lh),
                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                )
            }
        }

        if (showGrid) {
            val c = Color.White.copy(alpha = 0.22f)
            for (i in 1..2) {
                val x = vpX + vpW * i / 3
                val y = vpY + vpH * i / 3
                drawLine(c, Offset(x, vpY), Offset(x, vpY + vpH), 1f)
                drawLine(c, Offset(vpX, y), Offset(vpX + vpW, y), 1f)
            }
        }

        if (showCrosshair) {
            val cx = vpX + vpW / 2
            val cy = vpY + vpH / 2
            val c = Color.White.copy(alpha = 0.7f)
            drawLine(c, Offset(cx - 16, cy), Offset(cx + 16, cy), 2f)
            drawLine(c, Offset(cx, cy - 16), Offset(cx, cy + 16), 2f)
        }

        if (showLevel) {
            val cx = vpX + vpW / 2
            val cy = vpY + vpH / 2
            val level = EisMath.isLevel(rollDeg)
            val c = if (level) LevelGreen else Color.White.copy(alpha = 0.75f)
            val half = vpW * 0.18f
            rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) {
                drawLine(c, Offset(cx - half, cy), Offset(cx + half, cy), 3f)
                drawCircle(c, radius = 4f, center = Offset(cx, cy))
            }
        }

        if (showTracker) {
            // Matches RenderThread.drawTracker: top-left box, 30% of preview width.
            val bw = vpW * 0.30f
            val bh = bw * sensorH / sensorW
            val bx = vpX + 12f
            val by = vpY + 12f
            drawRect(Color.White.copy(alpha = 0.6f), Offset(bx, by), Size(bw, bh), style = Stroke(2f))
            val frac = trackerFraction.coerceIn(0.02f, 1f)
            val iw = bw * frac
            val ih = bh * frac
            drawRect(
                color = com.twintake.camera.ui.theme.WarnAmber,
                topLeft = Offset(bx + (bw - iw) / 2, by + (bh - ih) / 2),
                size = Size(iw, ih), style = Stroke(2f),
            )
        }
    }
}
