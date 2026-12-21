package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = StudioAmberDeep,
    primaryContainer = StudioAmberContainer,
    onPrimaryContainer = StudioAmberLight,
    secondary = AnalogCoral,
    onSecondary = Color(0xFF2B0A03),
    secondaryContainer = AnalogCoralContainer,
    onSecondaryContainer = AnalogCoralText,
    tertiary = LosslessCyan,
    onTertiary = Color(0xFF06202F),
    tertiaryContainer = LosslessCyanContainer,
    onTertiaryContainer = Color(0xFFB7E6FC),
    background = ObsidianBg,
    onBackground = IvoryText,
    surface = CarbonSurface,
    onSurface = IvoryText,
    surfaceVariant = BronzeContainer,
    onSurfaceVariant = StoneMuted,
    surfaceContainerLowest = BronzeContainerLowest,
    surfaceContainerLow = BronzeContainerLow,
    surfaceContainer = BronzeContainer,
    surfaceContainerHigh = BronzeContainerHigh,
    surfaceContainerHighest = BronzeContainerHighest,
    outline = HairlineOutline,
    outlineVariant = HairlineSubtle,
    error = ErrorRed,
    onError = Color(0xFF2F0808),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFD0D0),
)

private val StudioLightColorScheme = lightColorScheme(
    primary = BurntAmber,
    onPrimary = Color.White,
    primaryContainer = BurntAmberContainer,
    onPrimaryContainer = Color(0xFF3E1C00),
    secondary = Terracotta,
    onSecondary = Color.White,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = Color(0xFF3B0D00),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = AlabasterBg,
    onBackground = EspressoInk,
    surface = WarmPaper,
    onSurface = EspressoInk,
    surfaceVariant = WarmSand,
    onSurfaceVariant = TaupeMuted,
    surfaceContainerLow = WarmSandLow,
    surfaceContainer = WarmSand,
    surfaceContainerHigh = WarmSandHigh,
    outline = WarmOutline,
    outlineVariant = WarmSandHigh,
)

val OndaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun OndaLocalTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = OndaTypography,
        shapes = OndaShapes,
        content = content,
    )
}
