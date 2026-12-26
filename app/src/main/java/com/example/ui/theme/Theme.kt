package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NexusDarkColorScheme = darkColorScheme(
    primary = NexusBallisticOrange,
    onPrimary = NexusTextPrimary,
    primaryContainer = NexusOrangeContainer,
    onPrimaryContainer = NexusBallisticOrange,
    secondary = NexusRadarCyan,
    onSecondary = NexusBgDeep,
    secondaryContainer = NexusCyanContainer,
    onSecondaryContainer = NexusRadarCyan,
    tertiary = NexusWarningAmber,
    onTertiary = NexusBgDeep,
    background = NexusBgDeep,
    onBackground = NexusTextPrimary,
    surface = NexusSurface,
    onSurface = NexusTextPrimary,
    surfaceVariant = NexusSurfaceHigh,
    onSurfaceVariant = NexusTextSecondary,
    outline = NexusSurfaceBorder,
    outlineVariant = NexusSurfaceHigh,
    error = NexusDangerRed,
    onError = NexusTextPrimary,
)

private val NexusShapes = Shapes(
    small = CutCornerShape(6.dp),
    medium = CutCornerShape(8.dp),
    large = CutCornerShape(12.dp),
    extraLarge = CutCornerShape(16.dp),
)

@Composable
fun NexusFrontTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NexusDarkColorScheme,
        typography = NexusTypography,
        shapes = NexusShapes,
        content = content,
    )
}
