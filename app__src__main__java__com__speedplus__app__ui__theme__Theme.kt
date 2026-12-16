package com.speedplus.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SpColors {
    val Background = Color(0xFF0B0D10)
    val Surface = Color(0xFF14171C)
    val SurfaceHigh = Color(0xFF1B1F26)
    val Outline = Color(0xFF2A2F38)
    val Accent = Color(0xFF4DD0E1)
    val TextPrimary = Color(0xFFF2F4F7)
    val TextSecondary = Color(0xFF9AA3AF)
    val Good = Color(0xFF4ADE80)
    val Warn = Color(0xFFFBBF24)
    val Bad = Color(0xFFF87171)
}

private val SpDarkScheme = darkColorScheme(
    primary = SpColors.Accent,
    onPrimary = Color(0xFF00363D),
    background = SpColors.Background,
    onBackground = SpColors.TextPrimary,
    surface = SpColors.Surface,
    onSurface = SpColors.TextPrimary,
    surfaceVariant = SpColors.SurfaceHigh,
    onSurfaceVariant = SpColors.TextSecondary,
    outline = SpColors.Outline
)

@Composable
fun SpeedPlusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SpDarkScheme, content = content)
}
