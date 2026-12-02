package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.theme.OnCamera
import kotlinx.coroutines.delay

/** Scrolling script overlay near the top of the viewfinder. Compose-only: never recorded. */
@Composable
fun TeleprompterOverlay(text: String, speed: Float, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    var offset by remember { mutableStateOf(0f) }
    var contentHeight by remember { mutableStateOf(1) }
    LaunchedEffect(text, speed) {
        offset = 0f
        while (true) {
            offset += speed * 1.5f
            if (offset > contentHeight) offset = 0f
            delay(16)
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = OnCamera,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 60.dp)
                .onSizeChanged { contentHeight = it.height }
                .offset(y = (-offset).dp),
        )
    }
}
