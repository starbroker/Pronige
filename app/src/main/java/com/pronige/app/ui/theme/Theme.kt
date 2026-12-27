package com.pronige.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val GlassScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    secondary = Dim,
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0D0D0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF16161A),
    onSurfaceVariant = Dim,
    outline = GlassStrokeTop,
    error = Color(0xFFE6E6E6),
    onError = Color.Black
)

@Composable
fun PronigeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GlassScheme,
        typography = PronigeTypography,
        content = content
    )
}
