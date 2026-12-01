package com.twintake.camera.ui.camera.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.twintake.camera.record.AudioLevel
import com.twintake.camera.ui.theme.LevelGreen
import com.twintake.camera.ui.theme.RecordRed
import com.twintake.camera.ui.theme.WarnAmber

/** Live segmented audio meter; pulses red when the input clips. */
@Composable
fun AudioMeter(level: AudioLevel, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "clip")
    val pulse by transition.animateFloat(
        initialValue = 0.4f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(350), RepeatMode.Reverse), label = "pulse",
    )
    Canvas(modifier = modifier.width(56.dp).height(14.dp)) {
        val segments = 12
        val gap = 2f
        val segW = (size.width - gap * (segments - 1)) / segments
        val lit = (level.peak * segments).toInt()
        for (i in 0 until segments) {
            val frac = i.toFloat() / segments
            val base = when {
                frac > 0.85f -> RecordRed
                frac > 0.6f -> WarnAmber
                else -> LevelGreen
            }
            val on = i < lit
            val color = if (level.clipping) RecordRed.copy(alpha = pulse)
            else if (on) base else Color.White.copy(alpha = 0.12f)
            drawRect(
                color = color,
                topLeft = Offset(i * (segW + gap), 0f),
                size = androidx.compose.ui.geometry.Size(segW, size.height),
            )
        }
    }
}
