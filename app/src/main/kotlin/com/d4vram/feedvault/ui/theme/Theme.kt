package com.d4vram.feedvault.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = SeaGlass, secondary = Coral, background = Ink, surface = InkSurface,
)
private val LightColors = lightColorScheme(
    primary = SeaGlassDark, secondary = Coral, background = Foam, surface = Foam,
)

/** Único punto de entrada del estilo: las pantallas nunca usan colores ni fuentes sueltos. */
@Composable
fun FeedVaultTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = FeedVaultTypography,
        shapes = FeedVaultShapes,
        content = content,
    )
}
