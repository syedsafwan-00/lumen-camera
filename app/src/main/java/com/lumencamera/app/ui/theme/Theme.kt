package com.lumencamera.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

object LumenColors {
    val Black = Color(0xFF000000)
    val SurfaceDark = Color(0xFF0E0E10)
    val Charcoal = Color(0xFF161619)
    val CharcoalElevated = Color(0xFF1E1E22)
    val Hairline = Color(0xFF2A2A2E)
    val HairlineSubtle = Color(0xFF1E1E21)
    val White = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF9E9EA6)
    val TextMuted = Color(0xFF6B6B73)
    val Accent = Color(0xFFE5A93C)
    val AccentDim = Color(0x33E5A93C)
    val RecordRed = Color(0xFFEF4444)
    val LevelGreen = Color(0xFF4ADE80)
    val Scrim = Color(0xB8000000)
    val ScrimLight = Color(0x66000000)
}

private val LumenDarkColorScheme = darkColorScheme(
    primary = LumenColors.Accent,
    onPrimary = LumenColors.Black,
    secondary = LumenColors.White,
    onSecondary = LumenColors.Black,
    background = LumenColors.Black,
    onBackground = LumenColors.White,
    surface = LumenColors.SurfaceDark,
    onSurface = LumenColors.White,
    surfaceVariant = LumenColors.Charcoal,
    onSurfaceVariant = LumenColors.TextSecondary,
    outline = LumenColors.Hairline,
    error = LumenColors.RecordRed,
    onError = LumenColors.White
)

@Composable
fun LumenCameraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LumenDarkColorScheme,
        typography = LumenTypography,
        content = content
    )
}
