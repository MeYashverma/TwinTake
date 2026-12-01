package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.TimerStyle

@Composable
fun CountdownOverlay(seconds: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(seconds.toString(), style = TimerStyle.copy(fontSize = 96.sp), color = OnCamera)
    }
}
