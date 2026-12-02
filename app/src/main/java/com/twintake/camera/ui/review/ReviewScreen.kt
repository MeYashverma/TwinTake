package com.twintake.camera.ui.review

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.domain.TimeFormat
import com.twintake.camera.ui.camera.ReviewPayload
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.CameraSurface
import com.twintake.camera.ui.theme.HudNumberStyle
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.TwinTakeTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(viewModel: ReviewViewModel, payload: ReviewPayload, onDone: () -> Unit) {
    LaunchedEffect(payload) { viewModel.load(payload) }
    // Stop + release playback when the review screen leaves composition (return to camera) so no player
    // keeps running in the background; pause (not release) when the app is backgrounded.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) viewModel.pausePlayback()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopAndRelease()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    TwinTakeTheme(forceDark = true) {
        Column(
            Modifier.fillMaxSize().background(CameraBlack).statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Review take", style = MaterialTheme.typography.titleLarge, color = OnCamera)
                HudIconButton(Icons.Filled.Close, "Done", onDone)
            }
            Text(
                when {
                    payload.frontBack -> "Back and front, side by side."
                    state.hasLandscape -> "Portrait and landscape, side by side."
                    else -> "Portrait take."
                },
                style = MaterialTheme.typography.bodyMedium, color = Muted,
            )
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (payload.frontBack) "Back" else "Portrait", style = MaterialTheme.typography.labelMedium, color = Muted)
                    SurfacePane(Modifier.fillMaxWidth().aspectRatio(9f / 16f)) { viewModel.attachPortraitSurface(it) }
                }
                if (state.hasLandscape) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (payload.frontBack) "Front" else "Landscape", style = MaterialTheme.typography.labelMedium, color = Muted)
                        SurfacePane(Modifier.fillMaxWidth().aspectRatio(if (payload.frontBack) 9f / 16f else 16f / 9f)) { viewModel.attachLandscapeSurface(it) }
                    }
                }
            }
            // Synced scrubber.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudIconButton(if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.playing) "Pause" else "Play", viewModel::togglePlay, active = true)
                Text(TimeFormat.scrub(state.positionUs), style = HudNumberStyle, color = OnCamera)
                Slider(
                    value = state.positionUs.toFloat().coerceIn(0f, state.durationUs.toFloat()),
                    onValueChange = { viewModel.seekTo(it.toLong()) },
                    valueRange = 0f..state.durationUs.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.weight(1f),
                )
                Text(TimeFormat.scrub(state.durationUs), style = HudNumberStyle, color = Muted)
            }
            // Trim range.
            Text("Trim", style = MaterialTheme.typography.labelMedium, color = Muted)
            RangeSlider(
                value = state.trimStartUs.toFloat()..state.trimEndUs.toFloat(),
                onValueChange = { viewModel.setTrim(it.start.toLong(), it.endInclusive.toLong()) },
                valueRange = 0f..state.durationUs.toFloat().coerceAtLeast(1f),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(TimeFormat.scrub(state.trimStartUs), style = HudNumberStyle, color = OnCamera)
                Text(TimeFormat.scrub(state.trimEndUs), style = HudNumberStyle, color = OnCamera)
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = com.twintake.camera.ui.theme.LevelGreen) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::exportOriginals, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text("Save originals") }
                Button(onClick = viewModel::trimAndSave, enabled = state.ready && !state.busy, modifier = Modifier.weight(1f)) {
                    Text(if (state.busy) "Working…" else "Trim & save")
                }
            }
        }
    }
}

@Composable
private fun SurfacePane(modifier: Modifier, attach: (android.view.Surface?) -> Unit) {
    Box(modifier.background(CameraSurface), contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) { attach(holder.surface) }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { attach(holder.surface) }
                        override fun surfaceDestroyed(holder: SurfaceHolder) { attach(null) }
                    })
                }
            },
        )
    }
}
