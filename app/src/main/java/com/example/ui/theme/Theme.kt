package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightVisionDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = Color.Black,
    primaryContainer = GlassSurfaceElevated,
    onPrimaryContainer = AmberGold,
    secondary = EmeraldLive,
    onSecondary = Color.Black,
    secondaryContainer = EmeraldSurface,
    onSecondaryContainer = EmeraldLive,
    tertiary = SkyGlow,
    onTertiary = Color.Black,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = GlassSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = RoseRec,
    onError = Color.White
)

@Composable
fun LightVisionTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LightVisionDarkColorScheme,
        typography = LightVisionTypography,
        content = content
    )
}
