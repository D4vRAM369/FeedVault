package com.d4vram.feedvault.model

/**
 * Medios dentro del texto: una línea «📷 N» o «🎬 N» (N desde 1, posición en los medios del post) marca dónde iba esa
 * foto o vídeo. La ponen los extractores (Reddit, artículos de X); el lector pinta el medio en su sitio.
 * Kotlin puro para poder probarlo.
 */
object InlineMedia {
    sealed interface Part {
        data class Text(val text: String) : Part
        /** [index]: desde 0, en la lista de medios del post. */
        data class Media(val index: Int) : Part
    }

    private val MARK = Regex("""^[ \t]*(?:📷|🎬) (\d+)[ \t]*$""", RegexOption.MULTILINE)

    /** Trocea el texto por las marcas que apuntan a un medio existente; las demás se quedan como texto. */
    fun split(text: String, mediaCount: Int): List<Part> {
        val parts = mutableListOf<Part>()
        var from = 0
        for (m in MARK.findAll(text)) {
            val index = m.groupValues[1].toInt() - 1
            if (index !in 0 until mediaCount) continue
            text.substring(from, m.range.first).trim().takeIf { it.isNotEmpty() }?.let { parts += Part.Text(it) }
            parts += Part.Media(index)
            from = m.range.last + 1
        }
        text.substring(from).trim().takeIf { it.isNotEmpty() }?.let { parts += Part.Text(it) }
        return parts
    }
}
