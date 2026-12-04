package com.d4vram.feedvault.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Contrato visual de Claude Design (FeedVaultTheme.kt del bundle, 2026-12-04): roles M3 completos.
// Tinta de mar nocturno + verde vidrio de mar; el terciario (coral) es SOLO para favoritos.

internal val LightColors = lightColorScheme(
    primary = Color(0xFF0A6A5B), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2EEDF), onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4A635E), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFE6DF), onSecondaryContainer = Color(0xFF06201B),
    tertiary = Color(0xFFA63F26), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD1), onTertiaryContainer = Color(0xFF3C0800),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F5F0), onBackground = Color(0xFF121D23),
    surface = Color(0xFFF7F5F0), onSurface = Color(0xFF121D23),
    surfaceVariant = Color(0xFFE5E3DC), onSurfaceVariant = Color(0xFF445259),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF1EFE9),
    surfaceContainer = Color(0xFFEBE9E2), surfaceContainerHigh = Color(0xFFE5E3DC),
    surfaceContainerHighest = Color(0xFFDFDDD5),
    outline = Color(0xFF74828A), outlineVariant = Color(0xFFC9CFCF),
    inverseSurface = Color(0xFF27343A), inverseOnSurface = Color(0xFFEDF2F2),
    inversePrimary = Color(0xFF7DD3C0), scrim = Color(0xFF081014),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF7DD3C0), onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF12473E), onPrimaryContainer = Color(0xFFA8F0DE),
    secondary = Color(0xFFB2CCC5), onSecondary = Color(0xFF1D352F),
    secondaryContainer = Color(0xFF26403A), onSecondaryContainer = Color(0xFFCDE8E1),
    tertiary = Color(0xFFFFA58E), onTertiary = Color(0xFF5B1A0A),
    tertiaryContainer = Color(0xFF6B2B1B), onTertiaryContainer = Color(0xFFFFDAD1),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0C151B), onBackground = Color(0xFFE2E9EB),
    surface = Color(0xFF0C151B), onSurface = Color(0xFFE2E9EB),
    surfaceVariant = Color(0xFF1B2A33), onSurfaceVariant = Color(0xFFA6B4BA),
    surfaceContainerLowest = Color(0xFF071015), surfaceContainerLow = Color(0xFF111C23),
    surfaceContainer = Color(0xFF15222A), surfaceContainerHigh = Color(0xFF1B2A33),
    surfaceContainerHighest = Color(0xFF24343E),
    outline = Color(0xFF73838B), outlineVariant = Color(0xFF2A3A44),
    inverseSurface = Color(0xFFE2E9EB), inverseOnSurface = Color(0xFF1F2A30),
    inversePrimary = Color(0xFF0A6A5B), scrim = Color(0xFF020609),
)

/** Velo oscuro sobre fotos (contadores, botones del carrusel): igual en los dos temas. */
internal val MediaScrim = Color(0x9E060E12)
