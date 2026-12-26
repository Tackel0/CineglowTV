package com.betterflix.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val BetterFlixDarkColors = darkColorScheme(
    primary = Color(0xFFE50914),
    onPrimary = Color.White,
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF0A0C12),
    background = Color(0xFF0A0C12),
    onBackground = Color.White,
    surface = Color(0xFF121826),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFFCBD5E1)
)

@Composable
fun BetterFlixTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BetterFlixDarkColors,
        content = content
    )
}
