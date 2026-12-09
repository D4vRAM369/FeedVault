package com.d4vram.feedvault.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.d4vram.feedvault.NoteFont
import com.d4vram.feedvault.R

// Fuentes SIL OFL 1.1 (licencias en assets/licenses/): Newsreader (serif de lectura, variable wght + opsz)
// e Instrument Sans (UI, variable wght). Un solo archivo variable por familia; minSdk 26 aplica los ejes.

@OptIn(ExperimentalTextApi::class)
private fun newsreader(weight: Int, opticalSize: Float, italic: Boolean = false) = Font(
    resId = if (italic) R.font.newsreader_italic else R.font.newsreader,
    weight = FontWeight(weight),
    style = if (italic) FontStyle.Italic else FontStyle.Normal,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize)),
)

@OptIn(ExperimentalTextApi::class)
private fun instrumentSans(weight: Int) = Font(
    resId = R.font.instrument_sans,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Newsreader con tamaño óptico de texto (cuerpo, extractos, notas). */
val NewsreaderText = FontFamily(
    newsreader(400, 16f), newsreader(500, 16f), newsreader(400, 16f, italic = true),
)

/** Newsreader con tamaño óptico de titular (Library, estados vacíos). */
val NewsreaderDisplay = FontFamily(newsreader(400, 36f), newsreader(500, 36f))

val InstrumentSans = FontFamily(instrumentSans(400), instrumentSans(500), instrumentSans(600), instrumentSans(700))

internal val FeedVaultTypography = Typography(
    displaySmall = TextStyle(fontFamily = NewsreaderDisplay, fontSize = 36.sp, lineHeight = 44.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = NewsreaderDisplay, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = NewsreaderDisplay, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = NewsreaderDisplay, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = NewsreaderText, fontSize = 19.sp, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontFamily = InstrumentSans, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = InstrumentSans, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
)

/** Estilos del diseño que no son un rol de M3. Siempre desde aquí, nunca sueltos en las pantallas. */
object FeedVaultText {
    /** Marea: título de la pestaña (cursiva serif). */
    val mareaTitle = TextStyle(fontFamily = NewsreaderDisplay, fontStyle = FontStyle.Italic, fontSize = 28.sp, lineHeight = 32.sp)

    /** Marea: texto del post sin medios (grande) y con medios. */
    val mareaText = TextStyle(fontFamily = NewsreaderText, fontSize = 26.sp, lineHeight = 38.sp, letterSpacing = (-0.1).sp)
    val mareaTextWithMedia = TextStyle(fontFamily = NewsreaderText, fontSize = 20.sp, lineHeight = 30.sp, letterSpacing = (-0.1).sp)

    /** Extracto de la tarjeta de post. */
    val cardExcerpt = TextStyle(fontFamily = NewsreaderText, fontSize = 15.sp, lineHeight = 22.sp)

    /** Resultado de búsqueda. */
    val searchSnippet = TextStyle(fontFamily = NewsreaderText, fontSize = 16.sp, lineHeight = 24.sp)

    /** Nota del usuario en el lector, con la fuente elegida en Ajustes. Mismo tamaño en todas para que no salte el diseño. */
    fun note(font: NoteFont) = when (font) {
        NoteFont.SANS -> TextStyle(fontFamily = InstrumentSans, fontSize = 16.sp, lineHeight = 24.sp)
        NoteFont.SERIF -> TextStyle(fontFamily = NewsreaderText, fontSize = 16.sp, lineHeight = 24.sp)
        NoteFont.ITALIC -> TextStyle(fontFamily = NewsreaderText, fontStyle = FontStyle.Italic, fontSize = 16.sp, lineHeight = 24.sp)
        // ponytail: monoespaciada del sistema (0 KB); varía algo según el fabricante, empaquetar una OFL si molesta.
        NoteFont.MONO -> TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 24.sp)
    }

    /** Etiqueta en mayúsculas (categoría, «Recent», secciones). */
    val overline = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.55.sp)

    /** Insignia de red: neutra y solo texto, nunca el logo ni el color de la red. */
    val networkBadge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp)

    /** Autor en tarjetas y filas. */
    val author = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)

    /** Metadatos secundarios (tiempo, contador de resultados). */
    val meta = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
}
