package com.osmanit.screenrecorder.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * One premium look everywhere, matching the icon: dark navy with gold accents. Deliberately not following the
 * wallpaper (dynamic color) or the system light theme, which made the app look plain and different on every phone.
 */
private val PremiumColorScheme = darkColorScheme(
    primary = Gold,
    onPrimary = OnGold,
    primaryContainer = GoldContainer,
    onPrimaryContainer = GoldLight,
    inversePrimary = GoldDeep,
    secondary = Steel,
    onSecondary = Midnight,
    // Selected chips, tonal buttons and similar "chosen" states read as gold, the app's accent, not blue
    secondaryContainer = GoldContainer,
    onSecondaryContainer = GoldLight,
    tertiary = RecordGlow,
    onTertiary = Midnight,
    tertiaryContainer = RedContainer,
    onTertiaryContainer = OnRedContainer,
    background = Midnight,
    onBackground = Ink,
    surface = Midnight,
    onSurface = Ink,
    surfaceVariant = NavySurfaceHigh,
    onSurfaceVariant = InkMuted,
    surfaceTint = Gold,
    surfaceDim = Midnight,
    surfaceBright = NavySurfaceHighest,
    surfaceContainerLowest = Midnight,
    surfaceContainerLow = NavySurface,
    surfaceContainer = NavySurface,
    surfaceContainerHigh = NavySurfaceHigh,
    surfaceContainerHighest = NavySurfaceHighest,
    inverseSurface = Ink,
    inverseOnSurface = Midnight,
    outline = Outline,
    outlineVariant = Hairline,
    error = ErrorSoft,
    errorContainer = RedContainer,
    onErrorContainer = OnRedContainer,
    scrim = Midnight,
)

private val PremiumShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun ScreenRecorderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PremiumColorScheme, typography = Typography, shapes = PremiumShapes, content = content)
}
