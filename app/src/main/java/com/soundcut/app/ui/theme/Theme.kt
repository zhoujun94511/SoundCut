package com.soundcut.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Aligned with SoundCut (声萃) Stitch Design System (soundcut_design_system.md)
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = Color(0xFF15803D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDCFCE7),
    onTertiaryContainer = Color(0xFF14532D),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFEEF2F7),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    surfaceContainerHighest = Color(0xFFD6DEE9),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFFE2E6F0),
    inverseSurface = Color(0xFF1E293B),
    inverseOnSurface = Color(0xFFF8FAFC),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = Color(0xFF14532D),
    onTertiaryContainer = Color(0xFFDCFCE7),
    background = Color(0xFF0F1219),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF171B26),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF252C3D),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF171B26),
    surfaceContainerLow = Color(0xFF1E2433),
    surfaceContainer = Color(0xFF252C3D),
    surfaceContainerHigh = Color(0xFF313A4F),
    surfaceContainerHighest = Color(0xFF3B4660),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF283044),
    inverseSurface = Color(0xFF1E293B),
    inverseOnSurface = Color(0xFFF8FAFC),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFEE2E2),
)

@Immutable
data class ExtractorSemanticColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val m4aAccent: Color,
    val m4aContainer: Color,
    val mp3Accent: Color,
    val mp3Container: Color,
    val wavAccent: Color,
    val wavContainer: Color,
    val flacAccent: Color,
    val flacContainer: Color,
    val oggAccent: Color,
    val oggContainer: Color,
    val electricCyan: Color,
    val cardBorder: Color,
)

private val LightSemanticColors = ExtractorSemanticColors(
    success = Color(0xFF15803D),
    successContainer = Color(0xFFDCFCE7),
    onSuccessContainer = Color(0xFF14532D),
    warning = Color(0xFFB45309),
    warningContainer = Color(0xFFFEF3C7),
    danger = Color(0xFFB91C1C),
    dangerContainer = Color(0xFFFEE2E2),
    m4aAccent = Color(0xFF1D4ED8),
    m4aContainer = Color(0xFFDBEAFE),
    mp3Accent = Color(0xFF0369A1),
    mp3Container = Color(0xFFE0F2FE),
    wavAccent = Color(0xFF4338CA),
    wavContainer = Color(0xFFE0E7FF),
    flacAccent = Color(0xFF15803D),
    flacContainer = Color(0xFFDCFCE7),
    oggAccent = Color(0xFFB45309),
    oggContainer = Color(0xFFFEF3C7),
    electricCyan = Color(0xFF0284C7),
    cardBorder = Color(0xFFE2E6F0),
)

private val DarkSemanticColors = ExtractorSemanticColors(
    success = Color(0xFF4ADE80),
    successContainer = Color(0xFF14532D),
    onSuccessContainer = Color(0xFFDCFCE7),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF451A03),
    danger = Color(0xFFF87171),
    dangerContainer = Color(0xFF450A0A),
    m4aAccent = Color(0xFF60A5FA),
    m4aContainer = Color(0xFF1E3A8A),
    mp3Accent = Color(0xFF38BDF8),
    mp3Container = Color(0xFF0C4A6E),
    wavAccent = Color(0xFFA5B4FC),
    wavContainer = Color(0xFF312E81),
    flacAccent = Color(0xFF4ADE80),
    flacContainer = Color(0xFF14532D),
    oggAccent = Color(0xFFFBBF24),
    oggContainer = Color(0xFF451A03),
    electricCyan = Color(0xFF38BDF8),
    cardBorder = Color(0xFF283044),
)

val LocalExtractorSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object ExtractorTheme {
    val semantic: ExtractorSemanticColors
        @Composable get() = LocalExtractorSemanticColors.current
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

private val AppTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun AudioExtractorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantics = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(LocalExtractorSemanticColors provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
