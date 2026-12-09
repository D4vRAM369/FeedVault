package com.d4vram.feedvault.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.d4vram.feedvault.NoteFont

/** Si el tema activo es oscuro: los colores de categoría dependen de él, no del esquema M3. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/**
 * Único punto de entrada del estilo: las pantallas nunca usan colores ni fuentes sueltos.
 * @param dynamicColor opcional (ajuste futuro): solo las familias primaria y secundaria siguen al fondo
 *   de pantalla; el coral de favoritos, el error, las superficies y las categorías conservan su significado.
 */
/** Fuente de las notas elegida en Ajustes: la leen el lector y su diálogo con `FeedVaultText.note(LocalNoteFont.current)`. */
val LocalNoteFont = staticCompositionLocalOf { NoteFont.SANS }

@Composable
fun FeedVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    noteFont: NoteFont = NoteFont.SANS,
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) DarkColors else LightColors
    val colors = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val ctx = LocalContext.current
        val dyn = if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        base.copy(
            primary = dyn.primary, onPrimary = dyn.onPrimary,
            primaryContainer = dyn.primaryContainer, onPrimaryContainer = dyn.onPrimaryContainer,
            secondary = dyn.secondary, onSecondary = dyn.onSecondary,
            secondaryContainer = dyn.secondaryContainer, onSecondaryContainer = dyn.onSecondaryContainer,
            inversePrimary = dyn.inversePrimary,
        )
    } else {
        base
    }
    CompositionLocalProvider(LocalDarkTheme provides darkTheme, LocalNoteFont provides noteFont) {
        MaterialTheme(colorScheme = colors, typography = FeedVaultTypography, shapes = FeedVaultShapes) {
            // Las pantallas pintan su fondo con background(), no con Surface: sin esto el texto sin color
            // explícito sale negro también en el tema oscuro.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides colors.onSurface, content = content)
        }
    }
}

/** Colores de una categoría (o de «Sin categoría» si es null) en el tema activo. */
@Composable
@ReadOnlyComposable
fun categoryColors(hue: CategoryHue?): CategoryColors = (hue ?: CategoryHue.Unsorted).colors(LocalDarkTheme.current)
