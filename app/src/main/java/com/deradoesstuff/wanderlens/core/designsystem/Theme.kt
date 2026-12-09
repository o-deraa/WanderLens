package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deradoesstuff.wanderlens.R

/**
 * WanderLens design tokens, taken from the Figma file (01 · Foundations).
 *
 * The UI is black and white: colour comes from photos, the map and Scout. There is deliberately
 * no accent colour, so primary is the near-black ink in light mode and white in dark mode.
 */
private object Neutral {
    val N0 = Color(0xFFFFFFFF)
    val N50 = Color(0xFFF5F5F5)
    val N75 = Color(0xFFEFEFEF)
    val N100 = Color(0xFFE5E5E5)
    val N200 = Color(0xFFDCDCDC)
    val N300 = Color(0xFFB5B5B5)
    val N400 = Color(0xFF8A8A8A)
    val N600 = Color(0xFF636363)
    val N700 = Color(0xFF3A3A3A)
    val N800 = Color(0xFF2C2C2C)
    val N850 = Color(0xFF1A1A1A)
    val N900 = Color(0xFF1B1B1B)
    val N950 = Color(0xFF121212)
}

private val LightColors = lightColorScheme(
    primary = Neutral.N850,
    onPrimary = Neutral.N0,
    primaryContainer = Neutral.N75,
    onPrimaryContainer = Neutral.N850,
    secondary = Neutral.N700,
    onSecondary = Neutral.N0,
    secondaryContainer = Neutral.N75,
    onSecondaryContainer = Neutral.N850,
    tertiary = Neutral.N600,
    onTertiary = Neutral.N0,
    tertiaryContainer = Neutral.N100,
    onTertiaryContainer = Neutral.N850,
    background = Neutral.N0,
    onBackground = Neutral.N850,
    surface = Neutral.N0,
    onSurface = Neutral.N850,
    surfaceVariant = Neutral.N75,
    onSurfaceVariant = Neutral.N600,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Neutral.N0,
    surfaceContainerLow = Neutral.N50,
    surfaceContainer = Neutral.N75,
    surfaceContainerHigh = Neutral.N100,
    surfaceContainerHighest = Neutral.N200,
    outline = Neutral.N300,
    outlineVariant = Neutral.N200,
    inverseSurface = Neutral.N850,
    inverseOnSurface = Neutral.N0,
    inversePrimary = Neutral.N0,
)

private val DarkColors = darkColorScheme(
    primary = Neutral.N0,
    onPrimary = Neutral.N950,
    primaryContainer = Neutral.N800,
    onPrimaryContainer = Neutral.N50,
    secondary = Neutral.N300,
    onSecondary = Neutral.N950,
    secondaryContainer = Neutral.N800,
    onSecondaryContainer = Neutral.N50,
    tertiary = Neutral.N300,
    onTertiary = Neutral.N950,
    tertiaryContainer = Neutral.N700,
    onTertiaryContainer = Neutral.N50,
    background = Neutral.N950,
    onBackground = Neutral.N50,
    surface = Neutral.N950,
    onSurface = Neutral.N50,
    surfaceVariant = Neutral.N800,
    onSurfaceVariant = Neutral.N300,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Neutral.N950,
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainer = Color(0xFF222222),
    surfaceContainerHigh = Neutral.N800,
    surfaceContainerHighest = Neutral.N700,
    outline = Color(0xFF5A5A5A),
    outlineVariant = Color(0xFF333333),
    inverseSurface = Neutral.N50,
    inverseOnSurface = Neutral.N850,
    inversePrimary = Neutral.N850,
)

/** Figtree ships as one variable font; each weight is a variation of the same file. */
@OptIn(ExperimentalTextApi::class)
private fun figtree(weight: FontWeight) = Font(
    resId = R.font.figtree,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Figtree = FontFamily(
    figtree(FontWeight.Normal),
    figtree(FontWeight.Medium),
    figtree(FontWeight.SemiBold),
    figtree(FontWeight.Bold),
)

private fun style(weight: FontWeight, size: Int, line: Int) = TextStyle(
    fontFamily = Figtree,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
)

/** Type ramp from Figma: Display/Headline/Title L-M-S, Body and Label. */
val WanderLensTypography = Typography(
    displayLarge = style(FontWeight.Bold, 40, 48),
    displayMedium = style(FontWeight.Bold, 32, 40),
    displaySmall = style(FontWeight.Bold, 28, 36),
    headlineLarge = style(FontWeight.Bold, 26, 34),
    headlineMedium = style(FontWeight.Bold, 22, 30),
    headlineSmall = style(FontWeight.Bold, 20, 28),
    titleLarge = style(FontWeight.Bold, 18, 26),
    titleMedium = style(FontWeight.SemiBold, 16, 24),
    titleSmall = style(FontWeight.SemiBold, 14, 20),
    bodyLarge = style(FontWeight.Normal, 16, 24),
    bodyMedium = style(FontWeight.Normal, 14, 20),
    bodySmall = style(FontWeight.Normal, 13, 18),
    labelLarge = style(FontWeight.SemiBold, 14, 20),
    labelMedium = style(FontWeight.SemiBold, 12, 16),
    labelSmall = style(FontWeight.SemiBold, 11, 16),
)

/** Radii from Figma: 6 / 8 / 12 / 16 / 24. Buttons and inputs use the 12 dp step. */
val WanderLensShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** User-selectable theme preference persisted locally on device. */
enum class AppThemeMode(val wire: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;

    companion object {
        fun fromWire(raw: String?): AppThemeMode =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

@Composable
fun WanderLensTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors: ColorScheme = if (dark) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = WanderLensTypography,
        shapes = WanderLensShapes,
    ) {
        // MaterialTheme alone does not set LocalContentColor; providing onBackground here
        // ensures plain Text/Icon inside Box/Column always adapts dynamically to light/dark mode.
        CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
            content()
        }
    }
}
