package com.glarry.filemanager.core.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Every colour the app uses, in one place. Screens keep using names like [TextPrimary]
 * or [SurfaceVariant]; those names now resolve to the active light / dark / AMOLED palette.
 *
 * The tokens are @Composable getters (not plain vals) so switching the theme recomposes
 * every screen without touching the ~200 call sites.
 */
data class GlarryPalette(
    val surface: Color,
    val background: Color,
    val surfaceVariant: Color,
    val divider: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentHover: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
)

val LightPalette = GlarryPalette(
    surface = Color(0xFFFFFFFF),
    background = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFF4F5F7),
    divider = Color(0xFFEEEEEE),
    border = Color(0xFFD5DAE2),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textTertiary = Color(0xFF9CA3AF),
    accent = Color(0xFF1A73E8),
    accentHover = Color(0xFF1557B0),
    accentSoft = Color(0xFFE8F0FE),
    success = Color(0xFF0F9D58),
    successSoft = Color(0xFFE6F4EA),
    warning = Color(0xFFF9AB00),
    warningSoft = Color(0xFFFEF7E0),
    danger = Color(0xFFD93025),
    dangerSoft = Color(0xFFFCE8E6),
)

val DarkPalette = GlarryPalette(
    surface = Color(0xFF121417),
    background = Color(0xFF0E1012),
    surfaceVariant = Color(0xFF1E2126),
    divider = Color(0xFF252A30),
    border = Color(0xFF3D4552),
    textPrimary = Color(0xFFE8EAED),
    textSecondary = Color(0xFF9AA0A6),
    textTertiary = Color(0xFF6B7280),
    accent = Color(0xFF8AB4F8),
    accentHover = Color(0xFFAECBFA),
    accentSoft = Color(0xFF1E2A3D),
    success = Color(0xFF81C995),
    successSoft = Color(0xFF17301F),
    warning = Color(0xFFFDD663),
    warningSoft = Color(0xFF322A16),
    danger = Color(0xFFF28B82),
    dangerSoft = Color(0xFF3A1D1B),
)

/** True black for OLED panels; saves battery and looks great at night. */
val AmoledPalette = DarkPalette.copy(
    surface = Color(0xFF000000),
    background = Color(0xFF000000),
    surfaceVariant = Color(0xFF0D0F11),
    divider = Color(0xFF1A1D21),
    border = Color(0xFF383F4B),
)

/** Warm cream & blush editorial palette inspired by Mark. */
val MarkLightPalette = GlarryPalette(
    surface = Color(0xFFFAF4F2),
    background = Color(0xFFF5ECE9),
    surfaceVariant = Color(0xFFF2E3DE),
    divider = Color(0xFFEADBD6),
    border = Color(0xFFDECAC3),
    textPrimary = Color(0xFF2C2220),
    textSecondary = Color(0xFF6E5D58),
    textTertiary = Color(0xFF9C8A84),
    accent = Color(0xFF5B4641),
    accentHover = Color(0xFF453430),
    accentSoft = Color(0xFFF6DDD7),
    success = Color(0xFF2E7D5B),
    successSoft = Color(0xFFDDEEE6),
    warning = Color(0xFFB7791F),
    warningSoft = Color(0xFFF7EBD2),
    danger = Color(0xFFB9433D),
    dangerSoft = Color(0xFFF8DFDD),
)

/** Warm espresso-charcoal & rose-sand dark palette inspired by Mark. */
val MarkDarkPalette = GlarryPalette(
    surface = Color(0xFF171312),
    background = Color(0xFF120E0D),
    surfaceVariant = Color(0xFF241D1B),
    divider = Color(0xFF302623),
    border = Color(0xFF453834),
    textPrimary = Color(0xFFF5ECE9),
    textSecondary = Color(0xFFB8A6A0),
    textTertiary = Color(0xFF85736D),
    accent = Color(0xFFE8BDB4),
    accentHover = Color(0xFFF2CFC7),
    accentSoft = Color(0xFF3A2A26),
    success = Color(0xFF8CCBA6),
    successSoft = Color(0xFF1B3025),
    warning = Color(0xFFE8C17B),
    warningSoft = Color(0xFF352B19),
    danger = Color(0xFFEE9B94),
    dangerSoft = Color(0xFF3D2220),
)

val LocalGlarryPalette = staticCompositionLocalOf { LightPalette }

private val palette: GlarryPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalGlarryPalette.current

// Surfaces -------------------------------------------------------------------------------------
val PureWhite: Color
    @Composable @ReadOnlyComposable get() = palette.surface

val OffWhite: Color
    @Composable @ReadOnlyComposable get() = palette.background

val SurfaceVariant: Color
    @Composable @ReadOnlyComposable get() = palette.surfaceVariant

val CardBackground: Color
    @Composable @ReadOnlyComposable get() = palette.surface

val DividerColor: Color
    @Composable @ReadOnlyComposable get() = palette.divider

val BorderSubtle: Color
    @Composable @ReadOnlyComposable get() = palette.border

// Typography -----------------------------------------------------------------------------------
val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = palette.textPrimary

val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = palette.textSecondary

val TextTertiary: Color
    @Composable @ReadOnlyComposable get() = palette.textTertiary

// Accent ---------------------------------------------------------------------------------------
val AccentBlue: Color
    @Composable @ReadOnlyComposable get() = palette.accent

val AccentBlueHover: Color
    @Composable @ReadOnlyComposable get() = palette.accentHover

val AccentBlueSoft: Color
    @Composable @ReadOnlyComposable get() = palette.accentSoft

// Semantic -------------------------------------------------------------------------------------
val SuccessGreen: Color
    @Composable @ReadOnlyComposable get() = palette.success

val SuccessGreenSoft: Color
    @Composable @ReadOnlyComposable get() = palette.successSoft

val WarningOrange: Color
    @Composable @ReadOnlyComposable get() = palette.warning

val WarningOrangeSoft: Color
    @Composable @ReadOnlyComposable get() = palette.warningSoft

val DangerRed: Color
    @Composable @ReadOnlyComposable get() = palette.danger

val DangerRedSoft: Color
    @Composable @ReadOnlyComposable get() = palette.dangerSoft

// File type badge colours (readable on both themes; literal values are intentional) -------------
val FolderYellow = Color(0xFFFBBC04)
val ImagePurple = Color(0xFFA142F4)
val VideoRed = Color(0xFFE8453C)
val AudioGreen = Color(0xFF34A853)
val DocumentBlue = Color(0xFF4285F4)
val ArchiveOrange = Color(0xFFFA903E)
val CodeCyan = Color(0xFF24B5CB)
val ApkTeal = Color(0xFF26A69A)
