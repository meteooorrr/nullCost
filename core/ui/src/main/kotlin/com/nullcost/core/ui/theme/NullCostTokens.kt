package com.nullcost.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Semantic finance & surface accent tokens complementing Material 3 [androidx.compose.material3.ColorScheme].
 */
@Immutable
data class NullCostExtendedColors(
    val income: Color,
    val incomeContainer: Color,
    val expense: Color,
    val expenseContainer: Color,
    val transfer: Color,
    val transferContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val subtleDivider: Color,
)

/**
 * Spacing scale used across nullCost screens and shared components.
 */
@Immutable
data class NullCostSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
)

val NullCostLightColorScheme = lightColorScheme(
    primary = Color(0xFF1F6E5C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4EFE6),
    onPrimaryContainer = Color(0xFF09382D),
    secondary = Color(0xFF4A635D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE7E3),
    onSecondaryContainer = Color(0xFF1B312C),
    tertiary = Color(0xFF3D5E78),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5E6F5),
    onTertiaryContainer = Color(0xFF0F2A3E),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF151A1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151A1E),
    surfaceVariant = Color(0xFFEDF1F4),
    onSurfaceVariant = Color(0xFF5A656E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F7F9),
    surfaceContainer = Color(0xFFEFF2F5),
    surfaceContainerHigh = Color(0xFFE7ECF0),
    surfaceContainerHighest = Color(0xFFDFE5EA),
    outline = Color(0xFFC5CED6),
    outlineVariant = Color(0xFFE3E8EC),
    error = Color(0xFFC63D3D),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE7E7),
    onErrorContainer = Color(0xFF5F1414),
)

val NullCostDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7ED4BE),
    onPrimary = Color(0xFF06382D),
    primaryContainer = Color(0xFF145244),
    onPrimaryContainer = Color(0xFFC6F0E4),
    secondary = Color(0xFFB3CCC5),
    onSecondary = Color(0xFF1F3530),
    secondaryContainer = Color(0xFF354C46),
    onSecondaryContainer = Color(0xFFCFE7E0),
    tertiary = Color(0xFFA5C8E4),
    onTertiary = Color(0xFF103249),
    tertiaryContainer = Color(0xFF264962),
    onTertiaryContainer = Color(0xFFD2E7F8),
    background = Color(0xFF0F1417),
    onBackground = Color(0xFFE8EEF2),
    surface = Color(0xFF161C20),
    onSurface = Color(0xFFE8EEF2),
    surfaceVariant = Color(0xFF232B31),
    onSurfaceVariant = Color(0xFF9AA6B0),
    surfaceContainerLowest = Color(0xFF0C1013),
    surfaceContainerLow = Color(0xFF141A1E),
    surfaceContainer = Color(0xFF1B2227),
    surfaceContainerHigh = Color(0xFF232B31),
    surfaceContainerHighest = Color(0xFF2C363E),
    outline = Color(0xFF42505A),
    outlineVariant = Color(0xFF2A343B),
    error = Color(0xFFF28B82),
    onError = Color(0xFF5B1212),
    errorContainer = Color(0xFF8C2323),
    onErrorContainer = Color(0xFFFDE7E7),
)

val NullCostLightExtendedColors = NullCostExtendedColors(
    income = Color(0xFF1D8A65),
    incomeContainer = Color(0xFFE2F5EE),
    expense = Color(0xFFC94040),
    expenseContainer = Color(0xFFFCEAEA),
    transfer = Color(0xFF3F6C94),
    transferContainer = Color(0xFFE6F0F8),
    warning = Color(0xFFB87514),
    warningContainer = Color(0xFFFCF3E3),
    subtleDivider = Color(0xFFE6EBF0),
)

val NullCostDarkExtendedColors = NullCostExtendedColors(
    income = Color(0xFF6DD5B0),
    incomeContainer = Color(0xFF123B2D),
    expense = Color(0xFFF08787),
    expenseContainer = Color(0xFF471E1E),
    transfer = Color(0xFF8AB8E0),
    transferContainer = Color(0xFF1A3247),
    warning = Color(0xFFE8B25E),
    warningContainer = Color(0xFF423012),
    subtleDivider = Color(0xFF273138),
)

val NullCostTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val NullCostShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalNullCostColors = staticCompositionLocalOf { NullCostLightExtendedColors }
val LocalNullCostSpacing = staticCompositionLocalOf { NullCostSpacing() }
