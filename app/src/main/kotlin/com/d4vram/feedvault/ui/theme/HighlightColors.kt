package com.d4vram.feedvault.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Los cuatro colores de subrayado (D-077): amarillo, verde, azul y rosa. Sin nombre a propósito: cada cual decide qué
 * significa su color, y la interfaz no añade leyendas ni ajustes.
 */
object HighlightColors {
    const val COUNT = 4
    private val swatches = listOf(Color(0xFFF6D35B), Color(0xFF5FC9B0), Color(0xFF7FAEE8), Color(0xFFEE93AB))

    /** El punto de la barra y de los filtros: color pleno. */
    fun dot(index: Int): Color = swatches[index.mod(COUNT)]

    /** El rotulador sobre el texto: transparente para que la letra se lea igual en claro y en oscuro. */
    fun marker(index: Int, dark: Boolean): Color = dot(index).copy(alpha = if (dark) 0.5f else 0.75f)
}
