package com.twintake.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed

/**
 * A pro horizontal dial: tick ruler with a fixed center needle; drag left/right to change value.
 * Used for EV / Temp / Tint / ISO / Shutter / Blur and the zoom dial. Progress is 0..1.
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
    val tickColor = Muted.copy(alpha = if (enabled) 0.6f else 0.25f)
    val needle = if (enabled) accent else Muted.copy(alpha = 0.4f)
    // The drag callback must read the LATEST progress, not the value captured when the gesture
    // detector started. pointerInput is keyed only on `enabled`, so a plain `progress` closure goes
    // stale and every drag delta is added to a frozen base -> the dial never tracks the finger
    // (the "manual controls unresponsive" bug). rememberUpdatedState keeps the closure current.
    val latestProgress by rememberUpdatedState(progress)
    val latestOnProgress by rememberUpdatedState(onProgress)
    Column(
        modifier = modifier
            .semantics { contentDescription = "$label $valueLabel" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = dragAmount / size.width.toFloat()
                    latestOnProgress((latestProgress + delta).coerceIn(0f, 1f))
                }
            },
    ) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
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
            val ticks = 25
            val shift = (progress - 0.5f) * w * 0.8f
            for (i in 0..ticks) {
                val baseX = w * i / ticks
                val x = baseX - shift
                if (x < 0 || x > w) continue
                val major = i % 5 == 0
                val tickH = if (major) h * 0.7f else h * 0.4f
                drawLine(
                    color = tickColor,
                    start = Offset(x, h - tickH),
                    end = Offset(x, h),
                    strokeWidth = if (major) 2f else 1f,
                )
            }
            // Fixed center needle.
            drawLine(needle, Offset(w / 2, 0f), Offset(w / 2, h), strokeWidth = 3f)
        }
    }
}
