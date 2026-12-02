package com.twintake.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed

/**
 * A pro horizontal slider with a CONVENTIONAL direction: drag right -> value increases and the thumb
 * moves right with the finger; drag left -> decreases. A static tick ruler gives the camera-equipment
 * feel while a moving accent thumb + filled track show the current value unambiguously.
 *
 * The drag callback reads the LATEST progress via rememberUpdatedState (pointerInput is keyed only on
 * `enabled`), so the value tracks the finger continuously instead of a stale captured base.
 */
@Composable
fun DialSlider(
    label: String,
    valueLabel: String,
    progress: Float,
    onProgress: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = OnCamera,
) {
    val tickColor = Muted.copy(alpha = if (enabled) 0.5f else 0.2f)
    val trackColor = Muted.copy(alpha = if (enabled) 0.35f else 0.15f)
    val thumbColor = if (enabled) accent else Muted.copy(alpha = 0.4f)
    val fill = if (enabled) RecordRed.copy(alpha = 0.7f) else Muted.copy(alpha = 0.2f)
    val latestProgress by rememberUpdatedState(progress)
    val latestOnProgress by rememberUpdatedState(onProgress)
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .semantics { contentDescription = "$label $valueLabel" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                ) { change, dragAmount ->
                    change.consume()
                    val delta = dragAmount / size.width.toFloat()
                    latestOnProgress((latestProgress + delta).coerceIn(0f, 1f))
                }
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
            Text(valueLabel, style = HudNumberStyle, color = if (enabled) OnCamera else Muted)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(top = 6.dp),
        ) {
            val w = size.width
            val h = size.height
            val cy = h * 0.62f
            // Static tick ruler (camera-equipment aesthetic); does not move, so direction is unambiguous.
            val ticks = 25
            for (i in 0..ticks) {
                val x = w * i / ticks
                val major = i % 5 == 0
                val tickH = if (major) h * 0.30f else h * 0.16f
                drawLine(tickColor, Offset(x, cy - tickH), Offset(x, cy), strokeWidth = if (major) 2f else 1f)
            }
            // Track + filled portion up to the thumb.
            drawLine(trackColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 3f, cap = StrokeCap.Round)
            val px = (latestProgress.coerceIn(0f, 1f)) * w
            drawLine(fill, Offset(0f, cy), Offset(px, cy), strokeWidth = 3f, cap = StrokeCap.Round)
            // Moving thumb: same direction as the finger.
            drawLine(thumbColor, Offset(px, cy - h * 0.42f), Offset(px, cy + h * 0.28f), strokeWidth = 3f, cap = StrokeCap.Round)
            drawCircle(thumbColor, radius = 5.dp.toPx(), center = Offset(px, cy))
        }
    }
}
