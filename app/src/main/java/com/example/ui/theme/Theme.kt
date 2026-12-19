package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NocturneDarkColorScheme = darkColorScheme(
    primary = ElectricCoral,
    onPrimary = ObsidianCanvas,
    primaryContainer = CoralContainer,
    onPrimaryContainer = ElectricCoral,
    secondary = LuminousMint,
    onSecondary = ObsidianCanvas,
    secondaryContainer = MintContainer,
    onSecondaryContainer = LuminousMint,
    tertiary = MutedSilver,
    onTertiary = ObsidianCanvas,
    background = ObsidianCanvas,
    onBackground = OffWhite,
    surface = StudioSlate,
    onSurface = OffWhite,
    surfaceVariant = CarbonCard,
    onSurfaceVariant = MutedSilver,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = StudioSlate,
    surfaceContainer = CarbonCard,
    surfaceContainerHigh = ElevatedCarbon,
    surfaceContainerHighest = ElevatedCarbon,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder.copy(alpha = 0.55f),
    error = ErrorRose,
    onError = ObsidianCanvas,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorRose,
)

val NocturneShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NocturneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NocturneDarkColorScheme,
        typography = NocturneTypography,
        shapes = NocturneShapes,
        content = content,
    )
}
