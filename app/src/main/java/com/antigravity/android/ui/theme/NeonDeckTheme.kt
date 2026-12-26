package com.antigravity.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Cyberpunk color palette for NeonDeck (NEON//DECK).
 */
object NeonDeckColors {
    val VoidObsidian = Color(0xFF080B12)
    val DeckSlate = Color(0xFF0F1420)
    val GridPanel = Color(0xFF171F30)
    val ElectricCyan = Color(0xFF00F0FF)
    val DeepCyan = Color(0xFF002D33)
    val NeonMagenta = Color(0xFFFF2A85)
    val DeepMagenta = Color(0xFF3A081E)
    val AcidLime = Color(0xFFA8FF00)
    val AlertCrimson = Color(0xFFFF3B5C)
    val IceText = Color(0xFFE6F1FF)
    val MutedText = Color(0xFF8EA4C8)
    val CircuitOutline = Color(0xFF26354D)
}

private val NeonDeckDarkColorScheme = darkColorScheme(
    primary = NeonDeckColors.ElectricCyan,
    onPrimary = NeonDeckColors.VoidObsidian,
    primaryContainer = NeonDeckColors.DeepCyan,
    onPrimaryContainer = NeonDeckColors.ElectricCyan,
    secondary = NeonDeckColors.NeonMagenta,
    onSecondary = Color.White,
    secondaryContainer = NeonDeckColors.DeepMagenta,
    onSecondaryContainer = NeonDeckColors.NeonMagenta,
    tertiary = NeonDeckColors.AcidLime,
    onTertiary = NeonDeckColors.VoidObsidian,
    background = NeonDeckColors.VoidObsidian,
    onBackground = NeonDeckColors.IceText,
    surface = NeonDeckColors.DeckSlate,
    onSurface = NeonDeckColors.IceText,
    surfaceVariant = NeonDeckColors.GridPanel,
    onSurfaceVariant = NeonDeckColors.MutedText,
    outline = NeonDeckColors.CircuitOutline,
    error = NeonDeckColors.AlertCrimson,
    onError = Color.White,
)

private val NeonDeckTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        letterSpacing = 1.2.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = 0.6.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
    ),
)

@Composable
fun NeonDeckTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NeonDeckDarkColorScheme,
        typography = NeonDeckTypography,
        content = content,
    )
}
