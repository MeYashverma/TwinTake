package com.twintake.camera.ui.camera.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twintake.camera.domain.CaptureMode
import com.twintake.camera.domain.PhotoAspects
import com.twintake.camera.domain.PhotoFlash
import com.twintake.camera.domain.PhotoSettings
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.camera.PhotoReviewPayload
import com.twintake.camera.ui.components.HudIconButton
import com.twintake.camera.ui.components.liquidGlass
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.WarnAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** PHOTO/VIDEO segmented selector — the one functional accent, glass, ≥48dp targets. */
@Composable
fun ModeSelector(mode: CaptureMode, enabled: Boolean, onSelect: (CaptureMode) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.liquidGlass(RoundedCornerShape(50)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (m in listOf(CaptureMode.PHOTO, CaptureMode.VIDEO)) {
            val selected = m == mode
            Text(
                text = if (m == CaptureMode.PHOTO) "Photo" else "Video",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) OnCamera else Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(m) }
                    .semantics { contentDescription = "${if (m == CaptureMode.PHOTO) "Photo" else "Video"} mode" }
                    .padding(horizontal = 22.dp, vertical = 8.dp),
            )
        }
    }
}

/** Distinct white photo shutter (vs the red video button): haptic, capture animation, debounce upstream. */
@Composable
fun PhotoShutter(capturing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, sizeDp: Int = 84) {
    val haptic = LocalHapticFeedback.current
    val disc by animateFloatAsState(if (capturing) 0.82f else 1f, tween(120), label = "shutter")
    val inner = sizeDp * 0.76f
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(4.dp, OnCamera, CircleShape)
            .clickable(enabled = !capturing) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .semantics { contentDescription = "Take photo" }
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size((inner * disc).dp).clip(CircleShape).background(OnCamera))
    }
}

/**
 * PHOTO bottom controls: a compact quick-settings row (flash, timer, aspect, grid, settings), the white
 * shutter row (manual · shutter · gallery thumbnail), and the mode selector. The viewfinder stays the
 * largest region; everything here is compact glass with one accent.
 */
@Composable
fun PhotoBottomControls(
    state: CameraUiState,
    onShutter: () -> Unit,
    onManual: () -> Unit,
    onLastPhoto: () -> Unit,
    onAspect: (PhotoAspects) -> Unit,
    onFlash: () -> Unit,
    onTimer: () -> Unit,
    onGrid: () -> Unit,
    onSettings: () -> Unit,
    onToggleLayout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ps = state.photo.settings
    val flashDisabled = state.photo.disabledOptions.containsKey("flash")
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Quick settings row.
        Row(
            modifier = Modifier.liquidGlass(RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            HudIconButton(
                icon = when (ps.flash) { PhotoFlash.OFF -> Icons.Filled.FlashOff; PhotoFlash.ON -> Icons.Filled.FlashOn; PhotoFlash.AUTO -> Icons.Filled.FlashAuto },
                label = "Flash ${ps.flash.label}", onClick = onFlash, active = ps.flash != PhotoFlash.OFF, enabled = !flashDisabled,
            )
            TimerChip(seconds = ps.timerSeconds, onClick = onTimer)
            AspectChips(aspects = ps.aspects, onSelect = onAspect)
            HudIconButton(icon = Icons.Filled.GridOn, label = "Grid overlay", onClick = onGrid, active = ps.grid)
            // P4: a reversible PIP/Split toggle so the mini can be re-enabled indefinitely in PHOTO mode
            // (the mini's expand icon alone only shows in PIP, which made Split a one-way trap).
            HudIconButton(
                icon = Icons.Filled.PictureInPictureAlt, label = "Picture-in-picture preview",
                onClick = onToggleLayout, active = state.layout == com.twintake.camera.ui.camera.PreviewLayout.PIP,
            )
            HudIconButton(icon = Icons.Outlined.Settings, label = "Photo settings", onClick = onSettings, active = state.photo.settingsOpen)
        }
        // Shutter row.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                HudIconButton(icon = Icons.Filled.Tune, label = "Manual controls", onClick = onManual, active = state.manualDrawerOpen)
            }
            PhotoShutter(capturing = state.photo.capturing, onClick = onShutter)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                GalleryThumbnail(last = state.photo.lastPhoto, onClick = onLastPhoto)
            }
        }
    }
}

@Composable
private fun TimerChip(seconds: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (seconds == 0) "Timer off" else "Timer $seconds seconds" }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(Icons.Filled.Timer, null, tint = if (seconds > 0) WarnAmber else Muted, modifier = Modifier.size(18.dp))
        if (seconds > 0) Text("${seconds}s", style = MaterialTheme.typography.labelSmall, color = OnCamera)
    }
}

@Composable
private fun AspectChips(aspects: PhotoAspects, onSelect: (PhotoAspects) -> Unit) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.06f)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        for (a in listOf(PhotoAspects.BOTH, PhotoAspects.PORTRAIT_ONLY, PhotoAspects.LANDSCAPE_ONLY)) {
            val selected = a == aspects
            Text(
                text = a.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) OnCamera else Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(a) }
                    .semantics { contentDescription = "Aspect ${a.label}" }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            )
        }
    }
}

/** Recent-capture thumbnail (sampled, off-main decode) that opens the photo viewer; icon when empty. */
@Composable
private fun GalleryThumbnail(last: PhotoReviewPayload?, onClick: () -> Unit) {
    val context = LocalContext.current
    val ref = last?.portrait ?: last?.landscape
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, ref?.uri, ref?.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                if (ref?.uri != null) {
                    context.contentResolver.openInputStream(Uri.parse(ref.uri))?.use { BitmapFactory.decodeStream(it, null, opts) }
                } else if (ref?.path != null) {
                    BitmapFactory.decodeFile(ref.path, opts)
                } else null
            }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .clickable(enabled = last != null, onClick = onClick)
            .semantics { contentDescription = "Open last photo" },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
        } else {
            Icon(Icons.Outlined.PhotoLibrary, null, tint = if (last != null) OnCamera else Muted, modifier = Modifier.size(22.dp))
        }
    }
}
