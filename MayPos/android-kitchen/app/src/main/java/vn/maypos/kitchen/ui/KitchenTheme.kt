package vn.maypos.kitchen.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object KitchenColors {
    val Primary = Color(0xFF087F72)
    val Deep = Color(0xFF123E3A)
    val Background = Color(0xFFF3F6F8)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF182C35)
    val Muted = Color(0xFF566873)
    val Border = Color(0xFFD1DDE2)
    val PrimarySurface = Color(0xFFE4F4EE)
    val Ready = Color(0xFF9A5B08)
    val ReadySurface = Color(0xFFFFF2DC)
    val Error = Color(0xFFAA303D)
    val ErrorSurface = Color(0xFFFCEEF0)
}

private val KitchenColorScheme = lightColorScheme(
    primary = KitchenColors.Primary,
    onPrimary = KitchenColors.Surface,
    primaryContainer = KitchenColors.PrimarySurface,
    onPrimaryContainer = KitchenColors.Deep,
    inversePrimary = KitchenColors.PrimarySurface,
    secondary = KitchenColors.Deep,
    onSecondary = KitchenColors.Surface,
    secondaryContainer = KitchenColors.PrimarySurface,
    onSecondaryContainer = KitchenColors.Deep,
    tertiary = KitchenColors.Ready,
    onTertiary = KitchenColors.Surface,
    tertiaryContainer = KitchenColors.ReadySurface,
    onTertiaryContainer = KitchenColors.Ready,
    background = KitchenColors.Background,
    onBackground = KitchenColors.Ink,
    surface = KitchenColors.Surface,
    onSurface = KitchenColors.Ink,
    surfaceVariant = KitchenColors.Background,
    onSurfaceVariant = KitchenColors.Muted,
    surfaceTint = KitchenColors.Primary,
    inverseSurface = KitchenColors.Deep,
    inverseOnSurface = KitchenColors.Surface,
    error = KitchenColors.Error,
    onError = KitchenColors.Surface,
    errorContainer = KitchenColors.ErrorSurface,
    onErrorContainer = KitchenColors.Error,
    outline = KitchenColors.Muted,
    outlineVariant = KitchenColors.Border,
    scrim = KitchenColors.Ink,
    surfaceBright = KitchenColors.Surface,
    surfaceDim = KitchenColors.Background,
    surfaceContainerLowest = KitchenColors.Surface,
    surfaceContainerLow = KitchenColors.Background,
    surfaceContainer = KitchenColors.Background,
    surfaceContainerHigh = KitchenColors.Background,
    surfaceContainerHighest = KitchenColors.Border,
)

private val KitchenTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 52.sp),
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
)

private val KitchenShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
internal fun KitchenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KitchenColorScheme,
        typography = KitchenTypography,
        shapes = KitchenShapes,
        content = content,
    )
}
