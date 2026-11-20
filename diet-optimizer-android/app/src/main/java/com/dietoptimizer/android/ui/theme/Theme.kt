package com.dietoptimizer.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DietColors {
    val AppBackground = Color(0xFFF6F7F4)
    val CardSurface = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFE6EAE4)
    val PrimaryGreen = Color(0xFF2B6E48)
    val DarkForest = Color(0xFF10261A)
    val DarkForestTile = Color(0xFF1C3627)
    val DarkForestMutedText = Color(0xFFA3B8AC)

    val SoftGreenBg = Color(0xFFE6F2EA)
    val SoftGreenBorder = Color(0xFFB7D9C4)

    val MacroProtein = Color(0xFF2B6E48)
    val MacroFat = Color(0xFFC68B1C)
    val MacroCarbs = Color(0xFF3872B8)
    val MacroTrack = Color(0xFFE6EAE4)

    val WarningBg = Color(0xFFFFF4E0)
    val WarningBorder = Color(0xFFE9C98E)
    val WarningText = Color(0xFF7A4E0B)

    val ErrorBg = Color(0xFFFDECE8)
    val ErrorBorder = Color(0xFFE6AAA2)
    val ErrorText = Color(0xFFA62B1F)

    val TextPrimary = Color(0xFF171C19)
    val TextSecondary = Color(0xFF6C7570)
    val PillGray = Color(0xFFF2F4F0)
    val CharcoalBadge = Color(0xFF171C19)
}

private val LightColorScheme = lightColorScheme(
    primary = DietColors.PrimaryGreen,
    onPrimary = Color.White,
    primaryContainer = DietColors.SoftGreenBg,
    onPrimaryContainer = DietColors.PrimaryGreen,
    secondary = DietColors.DarkForest,
    onSecondary = Color.White,
    background = DietColors.AppBackground,
    onBackground = DietColors.TextPrimary,
    surface = DietColors.CardSurface,
    onSurface = DietColors.TextPrimary,
    surfaceVariant = DietColors.PillGray,
    onSurfaceVariant = DietColors.TextSecondary,
    outline = DietColors.CardBorder,
    error = DietColors.ErrorText,
    errorContainer = DietColors.ErrorBg,
    onErrorContainer = DietColors.ErrorText
)

private val DietTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        color = DietColors.TextPrimary
    ),
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        color = DietColors.TextPrimary
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        color = DietColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = DietColors.TextPrimary
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = DietColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = DietColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun DietOptimizerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = DietTypography,
        content = content
    )
}
