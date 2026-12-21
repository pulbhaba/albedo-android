package org.akbo.albedo.novels.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/** The app is dark-only, like the web frontend. */
internal val AlbedoColorScheme =
    darkColorScheme(
        primary = Blue2,
        onPrimary = Color.White,
        primaryContainer = Blue1,
        onPrimaryContainer = Color.White,
        secondary = Blue3,
        onSecondary = Black1,
        // Selected chips and toggles: a dark blue instead of the default purple.
        secondaryContainer = Blue1.copy(alpha = 0.35f).compositeOver(Black2),
        onSecondaryContainer = Gray1,
        tertiary = Green1,
        onTertiary = Black1,
        background = Black1,
        onBackground = Gray1,
        surface = Black1,
        onSurface = Gray1,
        surfaceVariant = Black3,
        onSurfaceVariant = Gray2,
        surfaceContainerLowest = Black5,
        surfaceContainerLow = Black2,
        surfaceContainer = Black2,
        surfaceContainerHigh = Black3,
        surfaceContainerHighest = Black3,
        outline = Black4,
        outlineVariant = Black4,
        error = Red1,
        onError = Color.White,
        scrim = Black5,
    )

@Composable
fun AlbedoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AlbedoColorScheme,
        typography = AlbedoTypography,
        content = content,
    )
}
