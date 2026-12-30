package com.glarry.filemanager.core.design

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private fun lightScheme(palette: GlarryPalette) = lightColorScheme(
    primary = palette.accent,
    onPrimary = Color.White,
    primaryContainer = palette.accentSoft,
    onPrimaryContainer = palette.accentHover,
    secondary = palette.textSecondary,
    onSecondary = Color.White,
    secondaryContainer = palette.surfaceVariant,
    onSecondaryContainer = palette.textPrimary,
    tertiary = palette.accent,
    onTertiary = Color.White,
    background = palette.background,
    onBackground = palette.textPrimary,
    surface = palette.surface,
    onSurface = palette.textPrimary,
    surfaceVariant = palette.surfaceVariant,
    onSurfaceVariant = palette.textSecondary,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FB),
    surfaceContainer = Color(0xFFF4F5F7),
    surfaceContainerHigh = Color(0xFFECEEF2),
    surfaceContainerHighest = Color(0xFFE2E6EC),
    outline = Color(0xFF94A3B8),
    outlineVariant = palette.border,
    error = palette.danger,
    onError = Color.White,
    errorContainer = palette.dangerSoft,
    onErrorContainer = palette.danger,
    surfaceTint = palette.surface,
    inverseSurface = palette.textPrimary,
    inverseOnSurface = palette.surface
)

private fun darkScheme(palette: GlarryPalette): ColorScheme {
    val amoled = palette.surface == Color.Black
    return darkColorScheme(
        primary = palette.accent,
        onPrimary = Color(0xFF0B1B33),
        primaryContainer = palette.accentSoft,
        onPrimaryContainer = palette.accentHover,
        secondary = palette.textSecondary,
        onSecondary = Color(0xFF101214),
        secondaryContainer = palette.surfaceVariant,
        onSecondaryContainer = palette.textPrimary,
        tertiary = palette.accent,
        onTertiary = Color(0xFF0B1B33),
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceVariant,
        onSurfaceVariant = palette.textSecondary,
        surfaceContainerLowest = if (amoled) Color(0xFF000000) else Color(0xFF0A0C0F),
        surfaceContainerLow = if (amoled) Color(0xFF0B0D10) else Color(0xFF15181D),
        surfaceContainer = if (amoled) Color(0xFF12151A) else Color(0xFF1B1F25),
        surfaceContainerHigh = if (amoled) Color(0xFF1A1F26) else Color(0xFF232830),
        surfaceContainerHighest = if (amoled) Color(0xFF242B34) else Color(0xFF2D333D),
        outline = if (amoled) Color(0xFF5F6B7C) else Color(0xFF687385),
        outlineVariant = palette.border,
        error = palette.danger,
        onError = Color(0xFF3A0906),
        errorContainer = palette.dangerSoft,
        onErrorContainer = palette.danger,
        surfaceTint = palette.surface,
        inverseSurface = palette.textPrimary,
        inverseOnSurface = palette.surface
    )
}

/**
 * Maps a Material You scheme onto our semantic tokens, so screens that use names like
 * [TextSecondary] or [SurfaceVariant] follow the wallpaper palette too. Success / warning
 * keep their meaning because Material has no equivalent slots for them.
 */
private fun ColorScheme.toGlarryPalette(dark: Boolean): GlarryPalette {
    val semanticBase = if (dark) DarkPalette else LightPalette
    return GlarryPalette(
        surface = surface,
        background = background,
        surfaceVariant = surfaceVariant,
        divider = outlineVariant,
        border = outline,
        textPrimary = onSurface,
        textSecondary = onSurfaceVariant,
        textTertiary = onSurfaceVariant.copy(alpha = 0.72f),
        accent = primary,
        accentHover = onPrimaryContainer,
        accentSoft = primaryContainer,
        success = semanticBase.success,
        successSoft = semanticBase.successSoft,
        warning = semanticBase.warning,
        warningSoft = semanticBase.warningSoft,
        danger = error,
        dangerSoft = errorContainer
    )
}

@Composable
fun GlarryTheme(
    content: @Composable () -> Unit
) {
    val mode by ThemePreferences.mode.collectAsState()
    val dynamicEnabled by ThemePreferences.dynamicColor.collectAsState()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT, ThemeMode.MARK_LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED, ThemeMode.MARK_DARK -> true
    }
    val context = LocalContext.current
    // Curated themes (AMOLED & Mark palettes) stay true to their colors without wallpaper override.
    val dynamicScheme = if (
        dynamicEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        mode != ThemeMode.AMOLED && mode != ThemeMode.MARK_LIGHT && mode != ThemeMode.MARK_DARK
    ) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val palette = when {
        dynamicScheme != null -> dynamicScheme.toGlarryPalette(dark)
        mode == ThemeMode.MARK_LIGHT -> MarkLightPalette
        mode == ThemeMode.MARK_DARK -> MarkDarkPalette
        mode == ThemeMode.AMOLED -> AmoledPalette
        dark -> DarkPalette
        else -> LightPalette
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = palette.surface.toArgb()
            window.navigationBarColor = palette.surface.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalGlarryPalette provides palette) {
        MaterialTheme(
            colorScheme = dynamicScheme ?: if (dark) darkScheme(palette) else lightScheme(palette),
            typography = GlarryTypography,
            content = content
        )
    }
}
