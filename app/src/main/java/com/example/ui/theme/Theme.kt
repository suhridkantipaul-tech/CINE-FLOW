package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CineFlowColorScheme = darkColorScheme(
    primary = CineAmber,
    onPrimary = CineObsidian,
    primaryContainer = CineElevated,
    onPrimaryContainer = CineIvory,
    secondary = CineCyan,
    onSecondary = CineObsidian,
    secondaryContainer = CineSlate,
    onSecondaryContainer = CineIvory,
    tertiary = CineCrimson,
    onTertiary = CineIvory,
    background = CineObsidian,
    onBackground = CineIvory,
    surface = CineCharcoal,
    onSurface = CineIvory,
    surfaceVariant = CineSlate,
    onSurfaceVariant = CineSilver,
    outline = CineBorder,
    outlineVariant = CineMuted,
    error = CineCrimson,
    onError = CineIvory
)

private val CineFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CineFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CineFlowColorScheme,
        typography = CineFlowTypography,
        shapes = CineFlowShapes,
        content = content
    )
}
