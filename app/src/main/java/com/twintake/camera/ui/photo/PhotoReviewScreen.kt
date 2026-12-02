package com.twintake.camera.ui.photo

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twintake.camera.domain.PhotoMetadata
import com.twintake.camera.ui.camera.PhotoReviewPayload
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.CameraBlack
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import kotlin.math.abs

/** Fullscreen photo viewer: one take's P+L crops, zoom/pan, swipe to switch, compare, real metadata. */
@Composable
fun PhotoReviewScreen(viewModel: PhotoReviewViewModel, payload: PhotoReviewPayload, onDone: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(payload) { viewModel.load(payload) }
    LaunchedEffect(state.deleted) { if (state.deleted) onDone() }

    val hasBoth = state.portrait != null && state.landscape != null
    Column(Modifier.fillMaxSize().background(CameraBlack).statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Take ${payload.takeNumber}", style = MaterialTheme.typography.titleMedium, color = OnCamera)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hasBoth) HudIconButton(icon = Icons.Filled.Compare, label = "Compare side by side", onClick = viewModel::toggleCompare, active = state.compare)
                HudIconButton(icon = Icons.Filled.Close, label = "Close", onClick = onDone)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (state.compare && hasBoth) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StillImage(state.portrait, Modifier.weight(1f))
                    StillImage(state.landscape, Modifier.weight(1f))
                }
            } else {
                val showing = if (state.showingPortrait) state.portrait ?: state.landscape else state.landscape ?: state.portrait
                ZoomableImage(
                    bitmap = showing,
                    resetKey = state.showingPortrait,
                    onSwipeNext = { if (hasBoth) { if (state.showingPortrait) viewModel.showLandscape() else viewModel.showPortrait() } },
                )
            }
        }

        // Grouped P/L switch (one take).
        if (hasBoth && !state.compare) {
            Row(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(50)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TakeTab("Portrait 9:16", state.showingPortrait, Modifier.weight(1f)) { viewModel.showPortrait() }
                TakeTab("Landscape 16:9", !state.showingPortrait, Modifier.weight(1f)) { viewModel.showLandscape() }
            }
        }

        val meta = if (state.showingPortrait) state.portraitMeta ?: state.landscapeMeta else state.landscapeMeta ?: state.portraitMeta
        meta?.let { MetadataPanel(it) }

        state.message?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.clickable { viewModel.dismissMessage() }) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            HudIconButton(icon = Icons.Filled.SaveAlt, label = "Export to gallery", onClick = viewModel::exportCurrent)
            HudIconButton(icon = Icons.Filled.IosShare, label = "Share", onClick = viewModel::shareCurrent)
            HudIconButton(icon = Icons.Filled.Delete, label = "Delete", onClick = viewModel::deleteCurrent)
        }
    }
}

@Composable
private fun TakeTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(50)).background(if (selected) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) OnCamera else Muted) }
}

@Composable
private fun StillImage(bitmap: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(CameraBlack), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

/** Pinch + double-tap zoom and pan; a horizontal drag at 1× switches to the other crop of the take. */
@Composable
private fun ZoomableImage(bitmap: ImageBitmap?, resetKey: Boolean, onSwipeNext: () -> Unit) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(resetKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(resetKey) { mutableFloatStateOf(0f) }
    var dragAccum by remember(resetKey) { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        if (bitmap == null) { Text("Loading…", color = Muted); return@BoxWithConstraints }
        Image(
            bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY }
                .pointerInput(resetKey) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.01f) { scale = 1f; offsetX = 0f; offsetY = 0f } else scale = 2.5f
                    })
                }
                .pointerInput(resetKey) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 6f)
                        if (newScale > 1.01f) {
                            scale = newScale
                            val boundX = (newScale - 1f) * maxW / 2f
                            val boundY = (newScale - 1f) * maxH / 2f
                            offsetX = (offsetX + pan.x).coerceIn(-boundX, boundX)
                            offsetY = (offsetY + pan.y).coerceIn(-boundY, boundY)
                            dragAccum = 0f
                        } else {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                            dragAccum += pan.x
                            if (abs(dragAccum) > 200f) { onSwipeNext(); dragAccum = 0f }
                        }
                    }
                },
        )
    }
}

@Composable
private fun MetadataPanel(meta: PhotoMetadata) {
    Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(meta.sizeLabel, style = MaterialTheme.typography.labelLarge, color = OnCamera)
        Text("${meta.isoLabel} · ${meta.shutterLabel} · ${meta.apertureLabel} · ${meta.focalLabel}", style = MaterialTheme.typography.labelSmall, color = Muted)
        Text("${meta.evLabel} · ${meta.fileSizeLabel}", style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}
