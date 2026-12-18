package dev.puremusic.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val PureMusicColors = darkColorScheme(
    primary = Color(0xFFFFD60A),
    onPrimary = Color(0xFF1E1B00),
    primaryContainer = Color(0xFF3D3500),
    onPrimaryContainer = Color(0xFFFFE98A),
    secondary = Color(0xFFFFD60A),
    onSecondary = Color(0xFF1E1B00),
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFFFD60A),
    tertiary = Color(0xFF8AB4F8),
    onTertiary = Color(0xFF0A1A2F),
    tertiaryContainer = Color(0xFF1B2E4A),
    onTertiaryContainer = Color(0xFFD3E4FF),
    background = Color.Black,
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0F0F10),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0B),
    surfaceContainer = Color(0xFF161618),
    surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    outline = Color(0xFF3A3A3C),
    outlineVariant = Color(0xFF2C2C2E),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF4A1C1C),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE6E6EA),
    inverseOnSurface = Color(0xFF1F2025),
    scrim = Color(0xFF000000),
)

@Composable
fun PureMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PureMusicColors, content = content)
}
