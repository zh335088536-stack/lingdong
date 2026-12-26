package com.personal.lingdong.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.personal.lingdong.data.model.AccentPreset
import com.personal.lingdong.data.model.ThemeMode

object LingDongTokens {
    val BgCanvas = Color(0xFF090B0E)
    val BgSurface = Color(0xFF12161C)
    val BgSurfaceElevated = Color(0xFF1A2029)
    val BorderSubtle = Color(0x14FFFFFF)
    val TextPrimary = Color(0xFFF3F6FA)
    val TextSecondary = Color(0xFF94A0B2)
    val TextTertiary = Color(0xFF5F6B7C)
    val SemanticWarning = Color(0xFFF5B041)
    val SemanticDanger = Color(0xFFF06464)
    val SemanticInfo = Color(0xFF5DA9FF)
    val SemanticSuccess = Color(0xFF22C55E)

    val BgCanvasLight = Color(0xFFF4F6F9)
    val BgSurfaceLight = Color(0xFFFFFFFF)
    val BgSurfaceElevatedLight = Color(0xFFEEF2F6)
    val BorderSubtleLight = Color(0x140F172A)
    val TextPrimaryLight = Color(0xFF0D1117)
    val TextSecondaryLight = Color(0xFF5B6574)
    val TextTertiaryLight = Color(0xFF8C96A5)
    val SemanticWarningLight = Color(0xFFB45309)
    val SemanticDangerLight = Color(0xFFDC2626)
    val SemanticInfoLight = Color(0xFF0369A1)
    val SemanticSuccessLight = Color(0xFF15803D)
}

@Immutable
data class LingDongColors(
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgSurfaceElevated: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accentElectric: Color,
    val accentGlow: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val success: Color
)

private fun buildPalette(dark: Boolean, accent: AccentPreset): LingDongColors {
    val accentColor = Color(if (dark) accent.darkHex else accent.lightHex)
    val glowColor = accentColor.copy(alpha = if (dark) 0.16f else 0.12f)
    return if (dark) {
        LingDongColors(
            bgCanvas = LingDongTokens.BgCanvas,
            bgSurface = LingDongTokens.BgSurface,
            bgSurfaceElevated = LingDongTokens.BgSurfaceElevated,
            borderSubtle = LingDongTokens.BorderSubtle,
            textPrimary = LingDongTokens.TextPrimary,
            textSecondary = LingDongTokens.TextSecondary,
            textTertiary = LingDongTokens.TextTertiary,
            accentElectric = accentColor,
            accentGlow = glowColor,
            warning = LingDongTokens.SemanticWarning,
            danger = LingDongTokens.SemanticDanger,
            info = LingDongTokens.SemanticInfo,
            success = LingDongTokens.SemanticSuccess
        )
    } else {
        LingDongColors(
            bgCanvas = LingDongTokens.BgCanvasLight,
            bgSurface = LingDongTokens.BgSurfaceLight,
            bgSurfaceElevated = LingDongTokens.BgSurfaceElevatedLight,
            borderSubtle = LingDongTokens.BorderSubtleLight,
            textPrimary = LingDongTokens.TextPrimaryLight,
            textSecondary = LingDongTokens.TextSecondaryLight,
            textTertiary = LingDongTokens.TextTertiaryLight,
            accentElectric = accentColor,
            accentGlow = glowColor,
            warning = LingDongTokens.SemanticWarningLight,
            danger = LingDongTokens.SemanticDangerLight,
            info = LingDongTokens.SemanticInfoLight,
            success = LingDongTokens.SemanticSuccessLight
        )
    }
}

val LocalLingDongColors = staticCompositionLocalOf {
    buildPalette(dark = true, accent = AccentPreset.FOREST_GREEN)
}

object LingDongType {
    val HeroNumber = TextStyle(
        fontSize = 56.sp,
        lineHeight = 62.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-1.5).sp,
        fontFeatureSettings = "tnum"
    )
    val StatValue = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )
    val ScreenTitle = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold
    )
    val CardTitle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    )
    val Body = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    )
    val BodyTabular = Body.copy(fontFeatureSettings = "tnum")
    val Caption = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
    val CaptionTabular = Caption.copy(fontFeatureSettings = "tnum")
}

private val M3Typography = Typography(
    displayLarge = LingDongType.HeroNumber,
    headlineSmall = LingDongType.ScreenTitle,
    titleMedium = LingDongType.CardTitle,
    bodyMedium = LingDongType.Body,
    labelMedium = LingDongType.Caption
)

@Composable
fun LingDongTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.FOREST_GREEN,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val customColors = buildPalette(dark = useDark, accent = accentPreset)
    val m3Scheme = if (useDark) {
        darkColorScheme(
            primary = customColors.accentElectric,
            onPrimary = LingDongTokens.BgCanvas,
            primaryContainer = customColors.accentGlow,
            onPrimaryContainer = customColors.accentElectric,
            secondary = LingDongTokens.SemanticInfo,
            onSecondary = Color(0xFF061B33),
            secondaryContainer = customColors.accentGlow,
            onSecondaryContainer = customColors.accentElectric,
            background = LingDongTokens.BgCanvas,
            onBackground = LingDongTokens.TextPrimary,
            surface = LingDongTokens.BgSurface,
            onSurface = LingDongTokens.TextPrimary,
            surfaceVariant = LingDongTokens.BgSurfaceElevated,
            onSurfaceVariant = LingDongTokens.TextSecondary,
            outline = LingDongTokens.BorderSubtle,
            error = LingDongTokens.SemanticDanger,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = customColors.accentElectric,
            onPrimary = Color.White,
            primaryContainer = customColors.accentGlow,
            onPrimaryContainer = customColors.accentElectric,
            secondary = LingDongTokens.SemanticInfo,
            onSecondary = Color.White,
            secondaryContainer = customColors.accentGlow,
            onSecondaryContainer = customColors.accentElectric,
            background = LingDongTokens.BgCanvasLight,
            onBackground = LingDongTokens.TextPrimaryLight,
            surface = LingDongTokens.BgSurfaceLight,
            onSurface = LingDongTokens.TextPrimaryLight,
            surfaceVariant = LingDongTokens.BgSurfaceElevatedLight,
            onSurfaceVariant = LingDongTokens.TextSecondaryLight,
            outline = LingDongTokens.BorderSubtleLight,
            error = LingDongTokens.SemanticDanger,
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalLingDongColors provides customColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = M3Typography,
            content = content
        )
    }
}
