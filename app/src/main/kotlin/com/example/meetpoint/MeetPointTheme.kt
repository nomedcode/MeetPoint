package com.example.meetpoint

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Values and their reasons are in DESIGN.md; contrast pairs were checked against WCAG AA.
// Roles DESIGN.md leaves out (surface variant, inverse, dim and bright) come from the Stitch export of the same system.
private val LightColors = lightColorScheme(
    primary = Color(0xFF003DCC),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1052FF),
    onPrimaryContainer = Color(0xFFE1E4FF),
    inversePrimary = Color(0xFFB8C4FF),
    secondary = Color(0xFF4659A8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF96A9FE),
    onSecondaryContainer = Color(0xFF263B89),
    tertiary = Color(0xFF4659A8),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF96A9FE),
    onTertiaryContainer = Color(0xFF263B89),
    background = Color(0xFFFBF8FF),
    onBackground = Color(0xFF191B25),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF191B25),
    surfaceVariant = Color(0xFFE0E1F6),
    onSurfaceVariant = Color(0xFF434656),
    surfaceTint = Color(0xFF003DCC),
    inverseSurface = Color(0xFF2E303A),
    inverseOnSurface = Color(0xFFF0EFFE),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF737688),
    outlineVariant = Color(0xFFC3C5D9),
    surfaceBright = Color(0xFFFBF8FF),
    surfaceDim = Color(0xFFD9D9E7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F2FF),
    surfaceContainer = Color(0xFFEDEDFB),
    surfaceContainerHigh = Color(0xFFE7E7F5),
    surfaceContainerHighest = Color(0xFFE1E1EF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB8C4FF),
    onPrimary = Color(0xFF002585),
    primaryContainer = Color(0xFF1052FF),
    onPrimaryContainer = Color(0xFFE1E4FF),
    inversePrimary = Color(0xFF004AF1),
    secondary = Color(0xFFB8C4FF),
    onSecondary = Color(0xFF112877),
    secondaryContainer = Color(0xFF2F4391),
    onSecondaryContainer = Color(0xFFA5B5FF),
    tertiary = Color(0xFFB8C4FF),
    onTertiary = Color(0xFF112877),
    tertiaryContainer = Color(0xFF2F4391),
    onTertiaryContainer = Color(0xFFA5B5FF),
    background = Color(0xFF11131C),
    onBackground = Color(0xFFE1E1EF),
    surface = Color(0xFF11131C),
    onSurface = Color(0xFFE1E1EF),
    surfaceVariant = Color(0xFF434656),
    onSurfaceVariant = Color(0xFFC3C5D9),
    surfaceTint = Color(0xFFB8C4FF),
    inverseSurface = Color(0xFFE1E1EF),
    inverseOnSurface = Color(0xFF2E303A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8D90A2),
    outlineVariant = Color(0xFF434656),
    surfaceBright = Color(0xFF373943),
    surfaceDim = Color(0xFF11131C),
    surfaceContainerLowest = Color(0xFF0C0E17),
    surfaceContainerLow = Color(0xFF191B25),
    surfaceContainer = Color(0xFF1D1F29),
    surfaceContainerHigh = Color(0xFF282934),
    surfaceContainerHighest = Color(0xFF33343F),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(24.dp),
)

// The bundled fonts are variable, so each weight is an instance of one file.
@OptIn(ExperimentalTextApi::class)
private fun variable(file: Int, vararg weights: Int) = FontFamily(
    weights.map { weight ->
        Font(file, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

private val RedHatText = variable(R.font.red_hat_text, 500, 600, 700)
private val RadioCanadaBig = variable(R.font.radio_canada_big, 400, 500, 600, 700)
private val SourceCodePro = variable(R.font.source_code_pro, 500)

private fun style(family: FontFamily, size: Int, weight: Int, lineHeight: Int, tracking: Double) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    fontWeight = FontWeight(weight),
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp,
)

// Token names from DESIGN.md; letter spacing follows the Stitch export.
private val HeadlineMd = style(RedHatText, 20, 600, 26, -0.2)

private val AppTypography = Typography(
    displaySmall = style(RedHatText, 28, 700, 34, -0.4),
    headlineLarge = style(RedHatText, 24, 700, 30, -0.3),
    headlineMedium = HeadlineMd,
    headlineSmall = HeadlineMd,
    titleLarge = style(RedHatText, 18, 600, 24, -0.1),
    titleMedium = style(RadioCanadaBig, 16, 600, 22, 0.0),
    titleSmall = style(RadioCanadaBig, 15, 600, 20, 0.0),
    bodyLarge = style(RadioCanadaBig, 15, 400, 22, 0.0),
    bodyMedium = style(RadioCanadaBig, 14, 400, 20, 0.0),
    bodySmall = style(RadioCanadaBig, 12, 400, 16, 0.1),
    labelLarge = style(RadioCanadaBig, 15, 600, 20, 0.0),
    labelMedium = style(RadioCanadaBig, 13, 500, 18, 0.1),
    labelSmall = style(RadioCanadaBig, 12, 600, 16, 0.2),
)

/** `mono-sm` from DESIGN.md, for coordinates and other fixed-width values. */
internal val MonoSmall = style(SourceCodePro, 12, 500, 16, 0.0)

@Composable
internal fun MeetPointTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}
