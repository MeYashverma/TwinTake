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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.FocusMapping
import com.twintake.camera.domain.ManualMapping
import com.twintake.camera.domain.ManualState
import com.twintake.camera.domain.WhiteBalance
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.components.DialSlider
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class ManualTab(val label: String) {
    EV("EV"), TEMP("Temp"), TINT("Tint"), ISO("ISO"), SHUTTER("Shutter"), BLUR("Blur"), FOCUS("Focus")
}

/**
 * Compact manual controls: a single-row tab bar (EV | Temp | Tint | ISO | Shutter | Blur) with ONE
 * active horizontal dial + Reset all. Two short rows keep ~75% of the live viewfinder visible so
 * exposure / white-balance / ISO / shutter / blur changes can be seen in real time. Every dial
 * drives the Camera2 repeating request (or the shader blur) via CameraViewModel.updateManual.
 */
@Composable
fun ManualDrawer(
    state: CameraUiState,
    onChange: ((ManualState) -> ManualState) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    manualOverride: ManualState? = null,
) {
    var active by remember { mutableStateOf(ManualTab.EV) }
    AnimatedVisibility(visible = state.manualDrawerOpen) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(18.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                for (tab in ManualTab.entries) {
                    val selected = tab == active
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        color = if (selected) OnCamera else Muted,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) RecordRed.copy(alpha = 0.9f) else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { active = tab }
                            .padding(vertical = 6.dp),
                    )
                }
                Text(
                    "Reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = RecordRed,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onReset)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }

            val m = manualOverride ?: state.manual
            when (active) {
                ManualTab.EV -> DialSlider("EV", ManualMapping.formatEv(m.ev), (m.ev + 3f) / 6f,
                    { p -> onChange { it.copy(ev = (p * 6f - 3f).coerceIn(-3f, 3f)) } })
                ManualTab.TEMP -> DialSlider("Temp", WhiteBalance.formatTemp(m.tempK), WhiteBalance.tempProgress(m.tempK),
                    { p -> onChange { it.copy(tempK = (WhiteBalance.TEMP_MIN + p * (WhiteBalance.TEMP_MAX - WhiteBalance.TEMP_MIN)).roundToInt()) } },
                    enabled = state.manualWbSupported)
                ManualTab.TINT -> DialSlider("Tint", WhiteBalance.formatTint(m.tint), WhiteBalance.tintProgress(m.tint),
                    { p -> onChange { it.copy(tint = (WhiteBalance.TINT_MIN + p * (WhiteBalance.TINT_MAX - WhiteBalance.TINT_MIN)).roundToInt()) } },
                    enabled = state.manualWbSupported)
                ManualTab.ISO -> DialSlider("ISO", m.iso?.toString() ?: "auto",
                    logProgress(m.iso?.toFloat() ?: state.isoMin.toFloat(), state.isoMin.toFloat(), state.isoMax.toFloat()),
                    { p -> onChange { it.copy(iso = logValue(p, state.isoMin.toFloat(), state.isoMax.toFloat()).roundToInt()) } },
                    enabled = state.manualSensorSupported)
                ManualTab.SHUTTER -> DialSlider("Shutter", m.shutterNs?.let { ManualMapping.formatShutter(it) } ?: "auto",
                    logProgress(m.shutterNs?.toFloat() ?: state.shutterMinNs.toFloat(), state.shutterMinNs.toFloat(), state.shutterMaxNs.toFloat()),
                    { p -> onChange { it.copy(shutterNs = logValue(p, state.shutterMinNs.toFloat(), state.shutterMaxNs.toFloat()).toLong()) } },
                    enabled = state.manualSensorSupported)
                ManualTab.BLUR -> DialSlider("Blur", "${(m.blur * 100).roundToInt()}%", m.blur,
                    { p -> onChange { it.copy(blur = p.coerceIn(0f, 1f)) } })
                ManualTab.FOCUS -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FocusModeChip("AF", selected = !m.focusMf, enabled = true) { onChange { it.copy(focusMf = false) } }
                        FocusModeChip("MF", selected = m.focusMf, enabled = state.manualFocusSupported) { onChange { it.copy(focusMf = true) } }
                    }
                    if (m.focusMf && state.manualFocusSupported) {
                        DialSlider("Focus", FocusMapping.label(m.focusProgress), m.focusProgress,
                            { p -> onChange { it.copy(focusProgress = p.coerceIn(0f, 1f)) } })
                    } else {
                        Text(
                            if (state.manualFocusSupported) "Continuous autofocus — tap the viewfinder to focus, long-press to lock."
                            else "Manual focus isn't available on this camera.",
                            style = MaterialTheme.typography.labelSmall, color = Muted,
                        )
                    }
                }
            }

            val unsupported = (active == ManualTab.TEMP || active == ManualTab.TINT) && !state.manualWbSupported ||
                (active == ManualTab.ISO || active == ManualTab.SHUTTER) && !state.manualSensorSupported
            if (unsupported) {
                Text("Not available on this camera.", style = MaterialTheme.typography.labelSmall, color = Muted)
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

/** Small AF / MF selector chip. Disabled (dimmed) when the lens has no manual focus. */
@Composable
private fun FocusModeChip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        textAlign = TextAlign.Center,
        color = if (!enabled) Muted.copy(alpha = 0.4f) else if (selected) OnCamera else Muted,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected && enabled) RecordRed.copy(alpha = 0.9f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}
