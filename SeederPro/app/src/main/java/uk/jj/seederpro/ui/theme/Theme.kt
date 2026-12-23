// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Brand {
    val Ink = Color(0xFF0A0E14)
    val Seed = Color(0xFF2EE6A6)
    val SeedDeep = Color(0xFF0FAF7C)
    val Indigo = Color(0xFF7C8CFF)
    val Amber = Color(0xFFFFB547)
    val Rose = Color(0xFFFF5C7A)
    val Sky = Color(0xFF5CC8FF)
}

@Immutable
data class Extra(
    val good: Color, val warn: Color, val bad: Color, val info: Color, val muted: Color,
    val cardTop: Color, val cardBottom: Color, val stroke: Color, val glow: Color, val dark: Boolean,
)

val LocalExtra = staticCompositionLocalOf { darkExtra }

private val darkExtra = Extra(
    good = Brand.Seed, warn = Brand.Amber, bad = Brand.Rose, info = Brand.Sky, muted = Color(0xFF8B9AAE),
    cardTop = Color(0xFF151E2C), cardBottom = Color(0xFF101722), stroke = Color(0x1FFFFFFF), glow = Brand.Seed.copy(alpha = 0.35f), dark = true,
)
private val lightExtra = Extra(
    good = Color(0xFF0B9E70), warn = Color(0xFFB86E00), bad = Color(0xFFD12F52), info = Color(0xFF1677C9), muted = Color(0xFF5E6B7C),
    cardTop = Color(0xFFFFFFFF), cardBottom = Color(0xFFF7F9FC), stroke = Color(0x14000000), glow = Brand.SeedDeep.copy(alpha = 0.25f), dark = false,
)

private val Dark: ColorScheme = darkColorScheme(
    primary = Brand.Seed, onPrimary = Brand.Ink, primaryContainer = Color(0xFF0F3B2F), onPrimaryContainer = Color(0xFFB8FFE4),
    secondary = Brand.Indigo, onSecondary = Color(0xFF0B0F2A), secondaryContainer = Color(0xFF232B5C), onSecondaryContainer = Color(0xFFDDE1FF),
    tertiary = Brand.Amber, onTertiary = Color(0xFF2A1A00),
    background = Brand.Ink, onBackground = Color(0xFFE8EEF6),
    surface = Color(0xFF0E141D), onSurface = Color(0xFFE8EEF6),
    surfaceVariant = Color(0xFF172131), onSurfaceVariant = Color(0xFFA9B6C8),
    surfaceContainer = Color(0xFF121A26), surfaceContainerHigh = Color(0xFF182233), surfaceContainerHighest = Color(0xFF1E2A3D),
    surfaceContainerLow = Color(0xFF0F1620), surfaceContainerLowest = Color(0xFF0A0F16),
    outline = Color(0xFF33425A), outlineVariant = Color(0xFF223047),
    error = Brand.Rose, onError = Color(0xFF2B0010),
)

private val Light: ColorScheme = lightColorScheme(
    primary = Color(0xFF0B9E70), onPrimary = Color.White, primaryContainer = Color(0xFFC9F7E6), onPrimaryContainer = Color(0xFF00382A),
    secondary = Color(0xFF4B5BE0), onSecondary = Color.White, secondaryContainer = Color(0xFFE0E3FF), onSecondaryContainer = Color(0xFF111A6B),
    tertiary = Color(0xFFB86E00),
    background = Color(0xFFF4F6FA), onBackground = Color(0xFF0E1622),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0E1622),
    surfaceVariant = Color(0xFFE9EEF5), onSurfaceVariant = Color(0xFF4F5D70),
    surfaceContainer = Color(0xFFF0F3F8), surfaceContainerHigh = Color(0xFFE9EDF4), surfaceContainerHighest = Color(0xFFE2E7EF),
    surfaceContainerLow = Color(0xFFF7F9FC), surfaceContainerLowest = Color.White,
    outline = Color(0xFFB7C2D0), outlineVariant = Color(0xFFD9E0EA),
    error = Color(0xFFD12F52),
)

private val Sans = FontFamily.SansSerif
private val Type = Typography(
    displaySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun SeederTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> false; 2 -> isSystemInDarkTheme(); else -> true }
    // the clock and battery follow Seeder Pro's own look, not the phone's, so they can always be read
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w -> androidx.core.view.WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    }
    CompositionLocalProvider(LocalExtra provides if (dark) darkExtra else lightExtra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = AppShapes, content = content)
    }
}

val extra: Extra @Composable get() = LocalExtra.current
