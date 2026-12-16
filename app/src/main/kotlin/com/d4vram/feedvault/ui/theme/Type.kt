package com.d4vram.feedvault.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.d4vram.feedvault.AppFont
import com.d4vram.feedvault.NoteFont
import com.d4vram.feedvault.R

// Fuentes SIL OFL 1.1 (licencias en assets/licenses/): Newsreader (serif de lectura, variable wght + opsz),
// Instrument Sans (UI, variable wght), Atkinson Hyperlegible Next (sans legible, wght 400–700) y Literata
// (serif de lectura, opsz + wght 400–600). Un solo archivo variable por familia; minSdk 26 aplica los ejes.
// Atkinson y Literata van recortadas a alfabeto latino y a esos pesos (fontTools) para pesar menos.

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

@OptIn(ExperimentalTextApi::class)
private fun atkinson(weight: Int) = Font(
    resId = R.font.atkinson_hyperlegible_next,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

@OptIn(ExperimentalTextApi::class)
private fun literata(weight: Int, opticalSize: Float) = Font(
    resId = R.font.literata,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize)),
)

val AtkinsonHyperlegible = FontFamily(atkinson(400), atkinson(500), atkinson(600), atkinson(700))
val LiterataText = FontFamily(literata(400, 12f), literata(500, 12f), literata(600, 12f))
val LiterataDisplay = FontFamily(literata(400, 36f), literata(500, 36f))

/** Familias de cada opción de «Fuente de la app»: títulos, lectura e interfaz (chips, botones, menús). */
private class AppFonts(val display: FontFamily, val reading: FontFamily, val ui: FontFamily, val serif: Boolean)

private fun fontsFor(font: AppFont) = when (font) {
    AppFont.SANS -> AppFonts(InstrumentSans, InstrumentSans, InstrumentSans, serif = false)
    AppFont.SERIF -> AppFonts(NewsreaderDisplay, NewsreaderText, InstrumentSans, serif = true)
    // Legible: también en la interfaz, que es donde más se confunden I, l y 1.
    AppFont.HYPERLEGIBLE -> AppFonts(AtkinsonHyperlegible, AtkinsonHyperlegible, AtkinsonHyperlegible, serif = false)
    AppFont.LITERATA -> AppFonts(LiterataDisplay, LiterataText, InstrumentSans, serif = true)
}

/** Familia de titular de cada opción: la muestra de Ajustes escribe cada nombre en su propia fuente. */
internal fun appFontDisplay(font: AppFont): FontFamily = fontsFor(font).display

/**
 * Escala tipográfica según la fuente elegida. Serif (Newsreader, Literata): títulos en peso normal y lectura a 19 sp.
 * Sans (Instrument, Atkinson): títulos en peso medio para no quedarse planos, y lectura a 17 sp, porque la sans se ve
 * más grande que la serif al mismo tamaño.
 */
internal fun feedVaultTypography(font: AppFont): Typography {
    val f = fontsFor(font)
    val titleWeight = if (f.serif) FontWeight.Normal else FontWeight.Medium
    return Typography(
        displaySmall = TextStyle(fontFamily = f.display, fontWeight = titleWeight, fontSize = 36.sp, lineHeight = 44.sp, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontFamily = f.display, fontWeight = titleWeight, fontSize = 28.sp, lineHeight = 36.sp),
        headlineSmall = TextStyle(fontFamily = f.display, fontWeight = titleWeight, fontSize = 24.sp, lineHeight = 32.sp),
        titleLarge = TextStyle(fontFamily = f.display, fontWeight = titleWeight, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontFamily = f.ui, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = TextStyle(fontFamily = f.ui, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = if (f.serif) TextStyle(fontFamily = f.reading, fontSize = 19.sp, lineHeight = 30.sp)
        else TextStyle(fontFamily = f.reading, fontSize = 17.sp, lineHeight = 27.sp),
        bodyMedium = TextStyle(fontFamily = f.ui, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontFamily = f.ui, fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontFamily = f.ui, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontFamily = f.ui, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontFamily = f.ui, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
    )
}

/** Estilos del diseño que no son un rol de M3. Siempre desde aquí, nunca sueltos en las pantallas. */
object FeedVaultText {
    /** Marea: título de la pestaña (cursiva serif, o sans media si la app va en sans). */
    val mareaTitle: TextStyle
        @Composable @ReadOnlyComposable get() = when (LocalAppFont.current) {
            // Solo Newsreader trae cursiva de verdad; a Literata no se le fuerza una cursiva sintética.
            AppFont.SERIF -> TextStyle(fontFamily = NewsreaderDisplay, fontStyle = FontStyle.Italic, fontSize = 28.sp, lineHeight = 32.sp)
            AppFont.LITERATA -> TextStyle(fontFamily = LiterataDisplay, fontSize = 28.sp, lineHeight = 32.sp)
            else -> TextStyle(fontFamily = fonts().display, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp)
        }

    /** Marea: texto del post sin medios (grande) y con medios. La sans, 2 sp menos (se ve más grande). */
    val mareaText: TextStyle
        @Composable @ReadOnlyComposable get() = reading(26, 38)
    val mareaTextWithMedia: TextStyle
        @Composable @ReadOnlyComposable get() = reading(20, 30)

    /** Extracto de la tarjeta de post. */
    val cardExcerpt: TextStyle
        @Composable @ReadOnlyComposable get() = reading(15, 22)

    /** Resultado de búsqueda. */
    val searchSnippet: TextStyle
        @Composable @ReadOnlyComposable get() = reading(16, 24)

    @Composable @ReadOnlyComposable
    private fun fonts() = fontsFor(LocalAppFont.current)

    /** Texto de lectura en la fuente elegida; en sans baja un punto el tamaño y conserva el interlineado. */
    @Composable @ReadOnlyComposable
    private fun reading(size: Int, line: Int): TextStyle {
        val f = fonts()
        return if (f.serif) TextStyle(fontFamily = f.reading, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (-0.1).sp)
        else TextStyle(fontFamily = f.reading, fontSize = (size - if (size >= 20) 2 else 1).sp, lineHeight = line.sp)
    }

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

/**
 * Texto que ya es grande (marca, texto de Marea): crece con la letra del sistema solo hasta [max]. Con la escala 2.0
 * no cabía y se cortaba («FeedVau») o se comía la pantalla. El texto normal crece sin límite: esto es solo para lo grande.
 */
@Composable
@ReadOnlyComposable
fun TextStyle.cappedScale(max: Float = 1.3f): TextStyle {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    return if (scale <= max) this else copy(fontSize = fontSize * (max / scale), lineHeight = lineHeight * (max / scale))
}
