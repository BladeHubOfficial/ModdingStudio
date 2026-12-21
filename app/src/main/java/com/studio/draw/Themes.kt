package com.studio.draw

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Each theme is a recognizable color style, not an exact clone of another app's UI.
class AppTheme(
    val label: String,
    val isLight: Boolean,
    val primary: Color,
    val onPrimary: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onSurface: Color,
    val background: Color,
    val backdrop: Int,
) {
    fun colorScheme(): ColorScheme = if (isLight)
        lightColorScheme(primary = primary, onPrimary = onPrimary, surface = surface, surfaceVariant = surfaceVariant,
            onSurface = onSurface, background = background)
    else darkColorScheme(primary = primary, onPrimary = onPrimary, surface = surface, surfaceVariant = surfaceVariant,
        onSurface = onSurface, background = background)
}

val THEMES = listOf(
    AppTheme("ModdingStudio Dark", false, Color(0xFFBCAFFF), Color(0xFF091A4F), Color(0xFF0E1530), Color(0xFF1C2650),
        Color(0xFFE6E6F5), Color(0xFF0E1530), android.graphics.Color.rgb(38, 40, 46)),
    AppTheme("ModdingStudio Light", true, Color(0xFF3F6DB5), Color.White, Color(0xFFF1F1F1), Color(0xFFD6D6D6),
        Color(0xFF1A1A1A), Color(0xFFF1F1F1), android.graphics.Color.rgb(192, 192, 192)),
    AppTheme("Adobe Animate Theme", false, Color(0xFFFF7A59), Color(0xFF2B0A00), Color(0xFF1E1E1E), Color(0xFF2D2D2D),
        Color(0xFFE8E8E8), Color(0xFF1E1E1E), android.graphics.Color.rgb(50, 50, 50)),
    AppTheme("Adobe Flash Theme", true, Color(0xFF3A6EA5), Color.White, Color(0xFFECECEC), Color(0xFFD9D9D9),
        Color(0xFF202020), Color(0xFFECECEC), android.graphics.Color.rgb(200, 200, 200)),
    AppTheme("ibisPaint Theme", false, Color(0xFF3E7BD6), Color.White, Color(0xFF16315A), Color(0xFF234472),
        Color(0xFFE8EEF8), Color(0xFF16315A), android.graphics.Color.rgb(192, 192, 192)),
    AppTheme("Clip Art Theme", true, Color(0xFF00A3A3), Color.White, Color(0xFFFAFAFA), Color(0xFFE0E0E0),
        Color(0xFF202020), Color(0xFFFAFAFA), android.graphics.Color.rgb(210, 210, 210)),
    AppTheme("Krita Theme", false, Color(0xFFFF8A33), Color(0xFF2B1500), Color(0xFF232323), Color(0xFF2E2E2E),
        Color(0xFFE8E8E8), Color(0xFF232323), android.graphics.Color.rgb(60, 60, 60)),
)
