package com.subooli.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection

@Immutable
data class SubooliColorScheme(
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgElevated: Color,
    val bgHover: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accent2: Color,
    val accentSoft: Color,
    val success: Color,
    val warning: Color,
    val danger: Color
)

val DarkSubooliColors = SubooliColorScheme(
    bgCanvas = Color(0xFF0E0F13),
    bgSurface = Color(0xFF16181F),
    bgElevated = Color(0xFF1E212B),
    bgHover = Color(0xFF262A36),
    borderSubtle = Color(0x14FFFFFF),
    borderStrong = Color(0x24FFFFFF),
    textPrimary = Color(0xFFF5F6FA),
    textSecondary = Color(0xFF9BA1B2),
    textMuted = Color(0xFF6C7285),
    accent = Color(0xFFFF5E3A),
    accent2 = Color(0xFFFF9F2E),
    accentSoft = Color(0x24FF5E3A),
    success = Color(0xFF22C55E),
    warning = Color(0xFFF59E0B),
    danger = Color(0xFFEF4444)
)

val LightSubooliColors = SubooliColorScheme(
    bgCanvas = Color(0xFFF8F8FA),
    bgSurface = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF1F2F6),
    bgHover = Color(0xFFE6E8EF),
    borderSubtle = Color(0x140F172A),
    borderStrong = Color(0x290F172A),
    textPrimary = Color(0xFF14161F),
    textSecondary = Color(0xFF555B6E),
    textMuted = Color(0xFF7C8296),
    accent = Color(0xFFE84B28),
    accent2 = Color(0xFFF58A1F),
    accentSoft = Color(0x1CE84B28),
    success = Color(0xFF16A34A),
    warning = Color(0xFFD97706),
    danger = Color(0xFFDC2626)
)

val LocalSubooliColors = staticCompositionLocalOf { DarkSubooliColors }

val SubooliFontFamily: FontFamily = FontFamily.SansSerif

private fun buildSubooliTypography(fontFamily: FontFamily): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = fontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = fontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = fontFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = fontFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = fontFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = fontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = fontFamily),
        titleMedium = base.titleMedium.copy(fontFamily = fontFamily),
        titleSmall = base.titleSmall.copy(fontFamily = fontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = fontFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = fontFamily),
        bodySmall = base.bodySmall.copy(fontFamily = fontFamily),
        labelLarge = base.labelLarge.copy(fontFamily = fontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = fontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = fontFamily)
    )
}

@Composable
fun SubooliTheme(
    darkTheme: Boolean = true,
    isRtl: Boolean = true,
    content: @Composable () -> Unit
) {
    val subooliColors = if (darkTheme) DarkSubooliColors else LightSubooliColors
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val materialColorScheme = if (darkTheme) {
        darkColorScheme(
            primary = subooliColors.accent,
            onPrimary = Color.White,
            secondary = subooliColors.accent2,
            onSecondary = Color(0xFF14161F),
            background = subooliColors.bgCanvas,
            onBackground = subooliColors.textPrimary,
            surface = subooliColors.bgSurface,
            onSurface = subooliColors.textPrimary,
            surfaceVariant = subooliColors.bgElevated,
            onSurfaceVariant = subooliColors.textSecondary,
            outline = subooliColors.borderStrong,
            outlineVariant = subooliColors.borderSubtle,
            error = subooliColors.danger,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = subooliColors.accent,
            onPrimary = Color.White,
            secondary = subooliColors.accent2,
            onSecondary = Color.White,
            background = subooliColors.bgCanvas,
            onBackground = subooliColors.textPrimary,
            surface = subooliColors.bgSurface,
            onSurface = subooliColors.textPrimary,
            surfaceVariant = subooliColors.bgElevated,
            onSurfaceVariant = subooliColors.textSecondary,
            outline = subooliColors.borderStrong,
            outlineVariant = subooliColors.borderSubtle,
            error = subooliColors.danger,
            onError = Color.White
        )
    }

    CompositionLocalProvider(
        LocalSubooliColors provides subooliColors,
        LocalLayoutDirection provides layoutDirection
    ) {
        MaterialTheme(
            colorScheme = materialColorScheme,
            typography = buildSubooliTypography(SubooliFontFamily),
            content = content
        )
    }
}
