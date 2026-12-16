package com.speedplus.app.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight

val ThemeColors = listOf(
    Color(0xFF39FF6A), Color(0xFFFF3B47), Color(0xFFFF8A1F), Color(0xFF3D8BFF), Color(0xFF22E6FF),
    Color(0xFFFF4FA3), Color(0xFFF5F5F5), Color(0xFFA970FF), Color(0xFFFFE433), Color(0xFFE0B64A)
)

object AppPrefs {
    private var prefs: SharedPreferences? = null
    var themeIndex by mutableStateOf(9)
        private set
    var bangla by mutableStateOf(false)
        private set

    fun load(context: Context) {
        val p = context.getSharedPreferences("speedplus_ui", Context.MODE_PRIVATE)
        prefs = p
        themeIndex = p.getInt("theme", 9).coerceIn(0, ThemeColors.lastIndex)
        bangla = p.getBoolean("bangla", false)
    }

    fun setTheme(index: Int) {
        themeIndex = index
        prefs?.edit()?.putInt("theme", index)?.apply()
    }

    fun setLanguage(isBangla: Boolean) {
        bangla = isBangla
        prefs?.edit()?.putBoolean("bangla", isBangla)?.apply()
    }
}

object SpColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF0C0C0E)
    val SurfaceHigh = Color(0xFF17171A)
    val Accent: Color get() = ThemeColors[AppPrefs.themeIndex]
    val Outline: Color get() = lerp(Color.Black, Accent, 0.4f)
    val TextPrimary = Color(0xFFF2F4F7)
    val TextSecondary = Color(0xFF9AA3AF)
    val Good = Color(0xFF4ADE80)
    val Warn = Color(0xFFFBBF24)
    val Bad = Color(0xFFF87171)
}

@Composable
fun SpeedPlusTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = SpColors.Accent,
        onPrimary = Color.Black,
        background = SpColors.Background,
        onBackground = SpColors.TextPrimary,
        surface = SpColors.Surface,
        onSurface = SpColors.TextPrimary,
        surfaceVariant = SpColors.SurfaceHigh,
        onSurfaceVariant = SpColors.TextSecondary,
        outline = SpColors.Outline
    )
    val base = Typography()
    val type = base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Black),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Black),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold)
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
