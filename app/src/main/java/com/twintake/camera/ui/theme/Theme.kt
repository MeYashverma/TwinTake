package com.twintake.camera.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark-first instrument panel. One functional accent (record red); everything else quiet.
val CameraBlack = Color(0xFF0A0A0B)
val CameraSurface = Color(0xFF161618)
val CameraSurfaceHigh = Color(0xFF232326)
val OnCamera = Color(0xFFF4F4F2)
val Muted = Color(0xFFA3A3A0)
val RecordRed = Color(0xFFE5484D)
val LevelGreen = Color(0xFF7BD88F)
val WarnAmber = Color(0xFFF5B84C)
val GuideWhite = Color(0x73FFFFFF)

private val DarkColors = darkColorScheme(
    primary = OnCamera,
    onPrimary = CameraBlack,
    secondary = RecordRed,
    onSecondary = Color.White,
    background = CameraBlack,
    onBackground = OnCamera,
    surface = CameraSurface,
    onSurface = OnCamera,
    surfaceVariant = CameraSurfaceHigh,
    onSurfaceVariant = Muted,
    error = RecordRed,
    onError = Color.White,
    outline = Color(0xFF3A3A3E),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A1A1C),
    onPrimary = Color.White,
    secondary = RecordRed,
    background = Color(0xFFF6F6F4),
    onBackground = Color(0xFF1A1A1C),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1C),
    surfaceVariant = Color(0xFFECECEA),
    onSurfaceVariant = Color(0xFF5A5A58),
    error = RecordRed,
)

/**
 * Camera and review screens are always dark (a viewfinder must be). Settings honors the user's
 * System/Light/Dark choice. [forceDark] pins the camera/review surfaces.
 */
@Composable
fun TwinTakeTheme(
    themeMode: String = "system",
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = forceDark || when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = TwinTakeTypography,
        content = content,
    )
}
