package com.d4vram.feedvault.ui.theme

import androidx.annotation.StringRes
import com.d4vram.feedvault.R
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Las 12 tonalidades de categoría del contrato visual. Cada una es un solo tono OKLCH; la luminosidad
 * la fija el tema, así todas cumplen AA como texto sobre su propio tinte en claro y en oscuro.
 */
enum class CategoryHue(val hue: Float, @StringRes val label: Int, val chroma: Float = 0.11f) {
    Tide(185f, R.string.hue_tide), Kelp(145f, R.string.hue_kelp), Moss(115f, R.string.hue_moss),
    Sand(85f, R.string.hue_sand), Amber(62f, R.string.hue_amber), Clay(45f, R.string.hue_clay, 0.07f),
    Coral(30f, R.string.hue_coral), Rose(355f, R.string.hue_rose), Plum(320f, R.string.hue_plum),
    Harbor(255f, R.string.hue_harbor), Lagoon(220f, R.string.hue_lagoon), Slate(240f, R.string.hue_slate, 0.03f);

    /**
     * Color que se guarda en `Category.colorArgb`: el punto del tema claro. Guardar el tono por nombre
     * habría exigido otra columna (esquema v1); con el ARGB, [fromArgb] recupera el tono exacto.
     */
    val seedArgb: Int get() = oklch(0.60f, chroma + 0.02f, hue).toArgbInt()

    companion object {
        /** «Sin categoría»: el gris pizarra, que no compite con las categorías de verdad. */
        val Unsorted = Slate

        /** Tono de un color guardado; si no es una semilla exacta (datos antiguos), el más parecido. */
        fun fromArgb(argb: Int): CategoryHue = entries.firstOrNull { it.seedArgb == argb }
            ?: entries.minBy { distance(it.seedArgb, argb) }

        private fun distance(a: Int, b: Int): Int {
            fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
            val dr = ch(a, 16) - ch(b, 16); val dg = ch(a, 8) - ch(b, 8); val db = ch(a, 0) - ch(b, 0)
            return dr * dr + dg * dg + db * db
        }
    }
}

/**
 * Colores derivados de un tono para un tema.
 * @property ink texto y etiqueta de la categoría.
 * @property tint relleno de chip seleccionado y del avatar (translúcido).
 * @property dot la «pestaña de índice» de la tarjeta y los puntos.
 * @property mediaTop @property mediaBottom degradado de marcador de posición cuando un medio no está en el móvil.
 * @property placeholderInk icono sobre ese degradado.
 */
@Immutable
data class CategoryColors(
    val ink: Color,
    val tint: Color,
    val dot: Color,
    val mediaTop: Color,
    val mediaBottom: Color,
    val placeholderInk: Color,
)

/** Fórmulas del prototipo de Claude Design (función `cc`), traducidas a sRGB. */
fun CategoryHue.colors(dark: Boolean): CategoryColors {
    val c = chroma
    return if (dark) {
        CategoryColors(
            ink = oklch(0.85f, c * 0.8f, hue),
            tint = oklch(0.80f, c, hue, alpha = 0.16f),
            dot = oklch(0.76f, c + 0.02f, hue),
            mediaTop = oklch(0.40f, c * 0.45f, hue),
            mediaBottom = oklch(0.27f, c * 0.35f, hue),
            placeholderInk = Color.White.copy(alpha = 0.55f),
        )
    } else {
        CategoryColors(
            ink = oklch(0.42f, c, hue),
            tint = oklch(0.62f, c, hue, alpha = 0.15f),
            dot = oklch(0.60f, c + 0.02f, hue),
            mediaTop = oklch(0.88f, c * 0.4f, hue),
            mediaBottom = oklch(0.78f, c * 0.55f, hue),
            placeholderInk = Color.Black.copy(alpha = 0.40f),
        )
    }
}

/**
 * OKLCH → sRGB (Björn Ottosson, «A perceptual color space for image processing», 2020).
 * Lo que queda fuera de gama se recorta canal a canal; los 12 tonos del diseño caen dentro.
 */
fun oklch(l: Float, c: Float, hueDegrees: Float, alpha: Float = 1f): Color {
    val h = Math.toRadians(hueDegrees.toDouble())
    val a = c * cos(h)
    val b = c * sin(h)
    val l_ = cube(l + 0.3963377774 * a + 0.2158037573 * b)
    val m_ = cube(l - 0.1055613458 * a - 0.0638541728 * b)
    val s_ = cube(l - 0.0894841775 * a - 1.2914855480 * b)
    val r = 4.0767416621 * l_ - 3.3077115913 * m_ + 0.2309699292 * s_
    val g = -1.2684380046 * l_ + 2.6097574011 * m_ - 0.3413193965 * s_
    val bl = -0.0041960863 * l_ - 0.7034186147 * m_ + 1.7076147010 * s_
    return Color(encode(r), encode(g), encode(bl), alpha)
}

private fun cube(x: Double) = x * x * x

/** Lineal → sRGB con su curva gamma, recortado a [0, 1]. */
private fun encode(linear: Double): Float {
    val v = if (linear <= 0.0031308) 12.92 * linear else 1.055 * linear.pow(1 / 2.4) - 0.055
    return v.coerceIn(0.0, 1.0).toFloat()
}

/** ARGB opaco redondeado a 8 bits por canal (lo que se guarda en Room). */
internal fun Color.toArgbInt(): Int {
    fun ch(x: Float) = (x * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(red) shl 16) or (ch(green) shl 8) or ch(blue)
}

/** Resplandor de Marea: degradado radial del tono en lo alto de la página. */
fun CategoryHue.glow(dark: Boolean): Color = if (dark) oklch(0.6f, chroma, hue, alpha = 0.22f) else oklch(0.8f, chroma, hue, alpha = 0.28f)
