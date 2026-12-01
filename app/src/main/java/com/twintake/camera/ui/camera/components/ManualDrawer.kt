package com.twintake.camera.ui.camera.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.ManualMapping
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.WhiteBalance
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.DialSlider
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Expandable manual-controls drawer: EV / Temp / Tint / ISO / Shutter / Blur + Reset all. */
@Composable
fun ManualDrawer(
    state: CameraUiState,
    onChange: ((ManualState) -> ManualState) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = state.manualDrawerOpen) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CameraSurface.copy(alpha = 0.96f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Manual controls", style = MaterialTheme.typography.titleMedium, color = OnCamera)
                Text(
                    "Reset all",
                    style = MaterialTheme.typography.labelMedium,
                    color = RecordRed,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onReset).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            val m = state.manual
            DialSlider("EV", ManualMapping.formatEv(m.ev), (m.ev + 3f) / 6f,
                { p -> onChange { it.copy(ev = (p * 6f - 3f).coerceIn(-3f, 3f)) } })
            DialSlider("Temp", WhiteBalance.formatTemp(m.tempK), WhiteBalance.tempProgress(m.tempK),
                { p -> onChange { it.copy(tempK = (WhiteBalance.TEMP_MIN + p * (WhiteBalance.TEMP_MAX - WhiteBalance.TEMP_MIN)).roundToInt()) } },
                enabled = state.manualWbSupported)
            DialSlider("Tint", WhiteBalance.formatTint(m.tint), WhiteBalance.tintProgress(m.tint),
                { p -> onChange { it.copy(tint = (WhiteBalance.TINT_MIN + p * (WhiteBalance.TINT_MAX - WhiteBalance.TINT_MIN)).roundToInt()) } },
                enabled = state.manualWbSupported)
            DialSlider("ISO", m.iso?.toString() ?: "auto", logProgress(m.iso?.toFloat() ?: state.isoMin.toFloat(), state.isoMin.toFloat(), state.isoMax.toFloat()),
                { p -> onChange { it.copy(iso = logValue(p, state.isoMin.toFloat(), state.isoMax.toFloat()).roundToInt()) } },
                enabled = state.manualSensorSupported)
            DialSlider("Shutter", m.shutterNs?.let { ManualMapping.formatShutter(it) } ?: "auto",
                logProgress(m.shutterNs?.toFloat() ?: state.shutterMinNs.toFloat(), state.shutterMinNs.toFloat(), state.shutterMaxNs.toFloat()),
                { p -> onChange { it.copy(shutterNs = logValue(p, state.shutterMinNs.toFloat(), state.shutterMaxNs.toFloat()).toLong()) } },
                enabled = state.manualSensorSupported)
            DialSlider("Blur", "${(m.blur * 100).roundToInt()}%", m.blur,
                { p -> onChange { it.copy(blur = p.coerceIn(0f, 1f)) } })
            if (!state.manualSensorSupported || !state.manualWbSupported) {
                Text("Some controls aren't available on this camera.", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }
}

private fun logProgress(value: Float, min: Float, max: Float): Float {
    if (max <= min) return 0f
    return (ln((value.coerceIn(min, max) / min).toDouble()) / ln((max / min).toDouble())).toFloat()
}

private fun logValue(progress: Float, min: Float, max: Float): Float =
    min * (max / min).toDouble().pow(progress.coerceIn(0f, 1f).toDouble()).toFloat()
