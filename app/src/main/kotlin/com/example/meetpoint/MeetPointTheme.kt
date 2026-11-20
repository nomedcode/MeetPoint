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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Values and their reasons are in DESIGN.md; contrast pairs were checked against WCAG AA.
private val LightColors = lightColorScheme(
    primary = Color(0xFF1251FE),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3EAFF),
    onPrimaryContainer = Color(0xFF00218A),
    secondary = Color(0xFF404958),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3EAFF),
    onSecondaryContainer = Color(0xFF00218A),
    tertiary = Color(0xFF404958),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF404958),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF404958),
    surfaceVariant = Color(0xFFE9EDF0),
    onSurfaceVariant = Color(0xFF5F6B7A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8FA),
    surfaceContainer = Color(0xFFF7F8FA),
    surfaceContainerHigh = Color(0xFFEEF1F4),
    surfaceContainerHighest = Color(0xFFE9EDF0),
    outline = Color(0xFF8A95A3),
    outlineVariant = Color(0xFFD4DCDF),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA8BFFF),
    onPrimary = Color(0xFF0A2A80),
    primaryContainer = Color(0xFF1A3A9E),
    onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Color(0xFFC3CAD3),
    onSecondary = Color(0xFF121418),
    secondaryContainer = Color(0xFF2A3550),
    onSecondaryContainer = Color(0xFFDCE4FF),
    tertiary = Color(0xFFC3CAD3),
    onTertiary = Color(0xFF121418),
    background = Color(0xFF121418),
    onBackground = Color(0xFFE3E7EC),
    surface = Color(0xFF121418),
    onSurface = Color(0xFFE3E7EC),
    surfaceVariant = Color(0xFF2C323A),
    onSurfaceVariant = Color(0xFFA9B2BE),
    surfaceContainerLowest = Color(0xFF0E1013),
    surfaceContainerLow = Color(0xFF1A1D22),
    surfaceContainer = Color(0xFF1E2228),
    surfaceContainerHigh = Color(0xFF252A31),
    surfaceContainerHighest = Color(0xFF2C323A),
    outline = Color(0xFF7C8693),
    outlineVariant = Color(0xFF3A424D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

private val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Bold),
    )
}

@Composable
internal fun MeetPointTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}
