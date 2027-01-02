package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.data.AppThemePreset

@Composable
fun PulseMusicTheme(
    preset: AppThemePreset = AppThemePreset.APPLE_GLASS,
    accentOverride: Int = 0,
    content: @Composable () -> Unit
) {
    val colorScheme = darkColorScheme(
        primary = (if (accentOverride != 0) Color(accentOverride) else Color(preset.primaryAccentHex)),
        onPrimary = Color.Black,
        primaryContainer = Color(preset.cardColorHex),
        onPrimaryContainer = (if (accentOverride != 0) Color(accentOverride) else Color(preset.primaryAccentHex)),
        secondary = Color(preset.secondaryAccentHex),
        onSecondary = Color.Black,
        surface = Color(preset.surfaceColorHex),
        onSurface = Color(preset.textColorHex),
        background = Color(preset.backgroundColorHex),
        onBackground = Color(preset.textColorHex),
        surfaceVariant = Color(preset.cardColorHex),
        onSurfaceVariant = Color(0xFFA0AEC0),
        outline = (if (accentOverride != 0) Color(accentOverride) else Color(preset.primaryAccentHex)).copy(alpha = 0.3f)
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    PulseMusicTheme(preset = AppThemePreset.APPLE_GLASS, content = content)
}
