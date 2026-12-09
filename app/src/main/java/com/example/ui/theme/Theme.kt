package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = CobaltSoft,
    onPrimaryContainer = BrandBlueDark,
    secondary = EmeraldGreen,
    onSecondary = Color.White,
    secondaryContainer = EmeraldSoft,
    onSecondaryContainer = EmeraldGreen,
    tertiary = AmberGold,
    onTertiary = Color.White,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = AmberOrange,
    background = CanvasLight,
    onBackground = TextDark,
    surface = CardSurface,
    onSurface = TextDark,
    surfaceVariant = MutedSurface,
    onSurfaceVariant = TextMuted,
    outline = CardBorder,
    error = CrimsonRed,
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = BrandBlueLight,
    onPrimary = Color.White,
    secondary = EmeraldGreen,
    tertiary = AmberGold,
    background = Color(0xFF0B1324),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF13203B),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E2E4F),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF283A5E),
    error = CrimsonRed
)

@Composable
fun MGTravelsTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
