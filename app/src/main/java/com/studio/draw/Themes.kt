package com.studio.draw

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Named app themes. ModdingStudio follows the Light/Dark switch; the others have their own fixed look.
object Themes {
    val names = listOf("ModdingStudio", "Adobe Animate", "Adobe Flash", "ibisPaint", "Clip Art", "Krita")

    fun isLight(name: String, current: Boolean): Boolean = when (name) {
        "Adobe Flash", "ibisPaint", "Clip Art" -> true
        "Adobe Animate", "Krita" -> false
        else -> current
    }

    fun scheme(name: String, light: Boolean): ColorScheme = when (name) {
        "Adobe Animate" -> darkColorScheme(
            primary = Color(0xFF2D8CEB), onPrimary = Color.White,
            background = Color(0xFF282828), surface = Color(0xFF323232), surfaceVariant = Color(0xFF454545),
            onBackground = Color(0xFFE6E6E6), onSurface = Color(0xFFE6E6E6), onSurfaceVariant = Color(0xFFCFCFCF))
        "Adobe Flash" -> lightColorScheme(
            primary = Color(0xFFC8321E), onPrimary = Color.White,
            background = Color(0xFFE8E8E8), surface = Color(0xFFEDEDED), surfaceVariant = Color(0xFFCFCFCF),
            onBackground = Color(0xFF1F1F1F), onSurface = Color(0xFF1F1F1F), onSurfaceVariant = Color(0xFF3A3A3A))
        "ibisPaint" -> lightColorScheme(
            primary = Color(0xFFEA4B6B), onPrimary = Color.White,
            background = Color(0xFFFAFAFA), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE6E6E6),
            onBackground = Color(0xFF222222), onSurface = Color(0xFF222222), onSurfaceVariant = Color(0xFF444444))
        "Clip Art" -> lightColorScheme(
            primary = Color(0xFF2E86DE), onPrimary = Color.White,
            background = Color(0xFFFFFBEF), surface = Color(0xFFFFFBEF), surfaceVariant = Color(0xFFFFE9A8),
            onBackground = Color(0xFF2B2B2B), onSurface = Color(0xFF2B2B2B), onSurfaceVariant = Color(0xFF4A4A4A))
        "Krita" -> darkColorScheme(
            primary = Color(0xFF3DAEE9), onPrimary = Color(0xFF0B1F2B),
            background = Color(0xFF2B2B2B), surface = Color(0xFF31363B), surfaceVariant = Color(0xFF3D4349),
            onBackground = Color(0xFFEFF0F1), onSurface = Color(0xFFEFF0F1), onSurfaceVariant = Color(0xFFBDC3C7))
        else -> if (light)
            lightColorScheme(primary = Color(0xFF3F6DB5), onPrimary = Color.White, surface = Color(0xFFF1F1F1),
                surfaceVariant = Color(0xFFD6D6D6), onSurface = Color(0xFF1A1A1A), background = Color(0xFFF1F1F1))
        else darkColorScheme(primary = Color(0xFFBCAFFF), onPrimary = Color(0xFF091A4F),
            surface = Color(0xFF0E1530), surfaceVariant = Color(0xFF1C2650))
    }
}
