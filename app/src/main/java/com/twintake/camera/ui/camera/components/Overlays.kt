package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twintake.camera.domain.EisMath
import com.twintake.camera.ui.camera.FocusTap
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.LevelGreen
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.WarnAmber
import kotlinx.coroutines.delay

/**
 * Single Lens full-screen viewfinder guides. The GL preview shows the whole upright sensor fitted
 * to the surface; this overlay draws the translucent 9:16 and 16:9 crop boxes (what each file keeps)
 * plus grid/crosshair/level. Everything here is Compose-only and is NEVER burned into recordings.
 * The viewport math mirrors RenderThread.fitViewport so the boxes line up with the preview.
 */
@Composable
fun FullSensorGuides(
    sensorW: Int,
    sensorH: Int,
    quarterTurns: Int,
    zoom: Float,
    rollDeg: Float,
    showFraming: Boolean,
    showGrid: Boolean,
    showCrosshair: Boolean,
    showLevel: Boolean,
    landscapeEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp) }
    Canvas(modifier = modifier) {
        val aspect = sensorH.toFloat() / sensorW   // upright sensor aspect (w/h)
        val surfaceAspect = size.width / size.height
        val vpW: Float; val vpH: Float; val vpX: Float; val vpY: Float
        if (surfaceAspect > aspect) {
            vpH = size.height; vpW = vpH * aspect; vpX = (size.width - vpW) / 2; vpY = 0f
        } else {
            vpW = size.width; vpH = vpW / aspect; vpX = 0f; vpY = (size.height - vpH) / 2
        }
        val sideways = quarterTurns % 2 == 1
        // Framing guides fade out as you zoom in (they describe the 1x sensor framing).
        val guideAlpha = (1f - ((zoom - 1f) / 2f)).coerceIn(0f, 1f)

        // Portrait (9:16) box: full sensor height, width = height * 9/16 (swapped when sideways).
        val (pw, ph) = if (!sideways) (vpH * 9f / 16f) to vpH else vpW to (vpW * 9f / 16f)
        val px = vpX + (vpW - pw) / 2
        val py = vpY + (vpH - ph) / 2

        if (showFraming && guideAlpha > 0.02f) {
            drawRect(Color.White.copy(alpha = 0.05f * guideAlpha), Offset(px, py), Size(pw, ph))
            drawRect(Color.White.copy(alpha = 0.55f * guideAlpha), Offset(px, py), Size(pw, ph), style = Stroke(2f))
            drawText(textMeasurer, "9:16", style = labelStyle, topLeft = Offset(px + 8f, py + 8f))
            if (landscapeEnabled) {
                val (lw, lh) = if (!sideways) vpW to (vpW * 9f / 16f) else (vpH * 9f / 16f) to vpH
                val lx = vpX + (vpW - lw) / 2
                val ly = vpY + (vpH - lh) / 2
                drawRect(
                    Color.White.copy(alpha = 0.4f * guideAlpha), Offset(lx, ly), Size(lw, lh),
                    style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                )
                drawText(textMeasurer, "16:9", style = labelStyle, topLeft = Offset(lx + 8f, ly + 8f))
            }
        }

        // Grid / crosshair / level live inside the primary (portrait) framing.
        if (showGrid) {
            val c = Color.White.copy(alpha = 0.2f)
            for (i in 1..2) {
                val x = px + pw * i / 3
                val y = py + ph * i / 3
                drawLine(c, Offset(x, py), Offset(x, py + ph), 1f)
                drawLine(c, Offset(px, y), Offset(px + pw, y), 1f)
            }
        }
        if (showCrosshair) {
            val cx = px + pw / 2; val cy = py + ph / 2
            val c = Color.White.copy(alpha = 0.7f)
            drawLine(c, Offset(cx - 16, cy), Offset(cx + 16, cy), 2f)
            drawLine(c, Offset(cx, cy - 16), Offset(cx, cy + 16), 2f)
        }
        if (showLevel) {
            val cx = px + pw / 2; val cy = py + ph / 2
            val level = EisMath.isLevel(rollDeg)
            val c = if (level) LevelGreen else Color.White.copy(alpha = 0.75f)
            val half = pw * 0.18f
            rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) {
                drawLine(c, Offset(cx - half, cy), Offset(cx + half, cy), 3f)
                drawCircle(c, radius = 4f, center = Offset(cx, cy))
            }
        }
    }
}

/**
 * Guides for ONE Front/Back panel (each panel already shows exactly its output framing).
 * Compose-only, never recorded.
 */
@Composable
fun PreviewGuides(
    rollDeg: Float,
    showGrid: Boolean,
    showCrosshair: Boolean,
    showLevel: Boolean,
    modifier: Modifier = Modifier,
    levelValid: Boolean = true,
) {
    val textMeasurer = rememberTextMeasurer()
    val angleStyle = remember { TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp) }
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
            val cx = size.width / 2; val cy = size.height / 2
            val c = Color.White.copy(alpha = 0.7f)
            drawLine(c, Offset(cx - 16, cy), Offset(cx + 16, cy), 2f)
            drawLine(c, Offset(cx, cy - 16), Offset(cx, cy + 16), 2f)
        }
        if (showLevel) {
            val cx = size.width / 2; val cy = size.height / 2
            val level = levelValid && EisMath.isLevel(rollDeg)
            val c = when {
                !levelValid -> Color.White.copy(alpha = 0.35f)
                level -> LevelGreen
                else -> Color.White.copy(alpha = 0.75f)
            }
            val half = size.minDimension * 0.16f
            // The bubble line stays horizontal when level; it tilts by the roll otherwise. Near
            // face-up/down (invalid) draw a faint dashed line + "—" so no false level is claimed.
            if (levelValid) {
                rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) {
                    drawLine(c, Offset(cx - half, cy), Offset(cx + half, cy), 3f)
                    drawCircle(c, radius = 4f, center = Offset(cx, cy))
                }
            } else {
                drawLine(c, Offset(cx - half, cy), Offset(cx + half, cy), 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            }
            // Numeric angle readout just below the line: clear level state + exact offset (P6).
            val label = if (!levelValid) "—" else {
                val r = com.twintake.camera.domain.LevelMath.normalize(rollDeg)
                if (level) "0.0°" else String.format("%+.1f°", r)
            }
            val style = if (level) angleStyle.copy(color = LevelGreen) else angleStyle
            val measured = textMeasurer.measure(label, style)
            drawText(measured, topLeft = Offset(cx - measured.size.width / 2f, cy + half * 0.35f + 6f))
        }
    }
}

/**
 * Rounded-corner frame for a SurfaceView panel. SurfaceView punches a hole in the window, so
 * Compose clip() cannot round its corners; paint the corner slivers with the screen background and
 * stroke a hairline border. Recording turns the border red.
 */
@Composable
fun PreviewFrame(
    recording: Boolean,
    corner: Dp = 18.dp,
    modifier: Modifier = Modifier,
    fillCorners: Boolean = true,
) {
    Canvas(modifier = modifier) {
        val r = corner.toPx()
        // SurfaceView panels (slot A) punch a hole in the window, so paint the corner slivers with the
        // stage background. TextureView panels (slot B) are already clipped to the rounded outline, so
        // painting slivers would put black wedges over the live preview behind — stroke the border only.
        if (fillCorners && r > 0f) {
            val path = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, 0f, size.width, size.height))
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
            }
            drawPath(path, CameraBlack)
        }
        drawRoundRect(
            color = if (recording) RecordRed else Color.White.copy(alpha = 0.14f),
            size = Size(size.width, size.height),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = if (recording) 3f else 1.5f),
        )
    }
}

/**
 * Transient tap-to-focus ring on the main viewfinder. Shows a high-contrast amber square + center dot
 * at the tapped point for ~700ms, then hides. Compose-only; never recorded. Gives immediate visual
 * confirmation that a focus/metering tap was registered (the AF trigger itself runs in CameraEngine).
 */
@Composable
fun FocusRing(tap: FocusTap?, modifier: Modifier = Modifier) {
    if (tap == null) return
    var visible by remember(tap) { mutableStateOf(true) }
    LaunchedEffect(tap) { delay(700); visible = false }
    if (!visible) return
    Canvas(modifier = modifier) {
        val cx = tap.x * size.width
        val cy = tap.y * size.height
        val r = 30.dp.toPx()
        drawRect(
            color = WarnAmber,
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2, r * 2),
            style = Stroke(width = 2.5.dp.toPx()),
        )
        drawCircle(color = WarnAmber, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}

// ZoomTrackerFrame removed (Iter16): the zoom guide map is now a dedicated floating GL window
// (RenderThread.drawGuideMap + GuideMapWindow), rounded in GL with transparent corners. The old
// in-main inset + black corner-sliver overlay is gone (it painted black wedges over the live feed).

/**
 * Bracket-corner viewfinder frame (Iteration 17 icon language, pro-camera reference). Four thin
 * L-shaped corner brackets inset from the edges — reads as a dedicated camera viewfinder without a
 * dominating grid. Compose-only; never recorded.
 */
@Composable
fun ViewfinderCorners(modifier: Modifier = Modifier, color: Color = Color.White.copy(alpha = 0.55f)) {
    Canvas(modifier = modifier) {
        val inset = 14.dp.toPx()
        val len = 22.dp.toPx()
        val sw = 2.dp.toPx()
        val l = inset; val t = inset; val r = size.width - inset; val b = size.height - inset
        // top-left
        drawLine(color, Offset(l, t), Offset(l + len, t), strokeWidth = sw)
        drawLine(color, Offset(l, t), Offset(l, t + len), strokeWidth = sw)
        // top-right
        drawLine(color, Offset(r, t), Offset(r - len, t), strokeWidth = sw)
        drawLine(color, Offset(r, t), Offset(r, t + len), strokeWidth = sw)
        // bottom-left
        drawLine(color, Offset(l, b), Offset(l + len, b), strokeWidth = sw)
        drawLine(color, Offset(l, b), Offset(l, b - len), strokeWidth = sw)
        // bottom-right
        drawLine(color, Offset(r, b), Offset(r - len, b), strokeWidth = sw)
        drawLine(color, Offset(r, b), Offset(r, b - len), strokeWidth = sw)
    }
}
