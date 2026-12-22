package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1F5D50),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCBE8DE),
    onPrimaryContainer = Color(0xFF07382E),
    secondary = Color(0xFF3F6358),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFBFDDD0),
    onSecondaryContainer = Color(0xFF1B332C),
    tertiary = Color(0xFF8A5A00),
    tertiaryContainer = Color(0xFFFFE2B3),
    onTertiaryContainer = Color(0xFF3F2800),
    background = Color(0xFFF7F9F6),
    surface = Color(0xFFF7F9F6),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEFF3EF),
    surfaceContainerHigh = Color(0xFFE8EEE9),
    surfaceContainerHighest = Color(0xFFD9E3DD),
    surfaceVariant = Color(0xFFDDE6E0),
    onSurface = Color(0xFF181D1A),
    onSurfaceVariant = Color(0xFF45524C),
    outline = Color(0xFF74827B),
    outlineVariant = Color(0xFFC2CEC7),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD3BF),
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF17493E),
    onPrimaryContainer = Color(0xFFCBE8DE),
    secondary = Color(0xFFB0CCC1),
    onSecondary = Color(0xFF1B352C),
    secondaryContainer = Color(0xFF2A4039),
    onSecondaryContainer = Color(0xFFDCE8E2),
    tertiary = Color(0xFFFFBF5C),
    tertiaryContainer = Color(0xFF5A3C00),
    onTertiaryContainer = Color(0xFFFFE2B3),
    background = Color(0xFF101513),
    surface = Color(0xFF101513),
    surfaceContainerLow = Color(0xFF181E1B),
    surfaceContainer = Color(0xFF1C2320),
    surfaceContainerHigh = Color(0xFF262E2A),
    surfaceContainerHighest = Color(0xFF323C37),
    surfaceVariant = Color(0xFF3B4742),
    onSurface = Color(0xFFE0E6E1),
    onSurfaceVariant = Color(0xFFBBC8C1),
    outline = Color(0xFF85938C),
    outlineVariant = Color(0xFF3F4B45),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
