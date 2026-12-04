package com.d4vram.feedvault.ui.search

import java.text.Normalizer

/** Fragmento de un resultado con la coincidencia resaltada. */
data class Snippet(val before: String, val hit: String, val after: String)

/** Traducción del texto del usuario a FTS4 y resaltado de coincidencias. Lógica pura, con tests. */
object SearchQuery {
    private val TOKEN = Regex("""[\p{L}\p{N}]+""")

    /**
     * «Pan con tomate» → `pan* con* tomate*`: cada palabra como prefijo y todas obligatorias (AND implícito).
     * Se tiran comillas, guiones y operadores: un `"` o un `NEAR` suelto rompería la consulta MATCH.
     * En minúsculas para que «and» u «or» no se lean como operadores. null si no queda nada que buscar.
     */
    fun toFts(raw: String): String? {
        val tokens = TOKEN.findAll(raw).map { it.value.lowercase() }.toList()
        return tokens.takeIf { it.isNotEmpty() }?.joinToString(" ") { "$it*" }
    }

    /** Minúsculas y sin tildes, letra a letra: misma longitud que el original para poder recortar. */
    fun fold(text: String): String = buildString(text.length) {
        text.forEach { c -> append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().lowercaseChar()) }
    }

    /**
     * Fragmento alrededor de la primera palabra buscada que aparezca, sin distinguir mayúsculas ni tildes
     * (igual que el índice FTS). Si ninguna aparece (coincidió el autor o la nota), el principio del texto.
     */
    fun snippet(text: String, raw: String, before: Int = 50, after: Int = 90): Snippet {
        val folded = fold(text)
        val tokens = TOKEN.findAll(raw).map { fold(it.value) }.filter { it.isNotEmpty() }
        val match = tokens.mapNotNull { t -> folded.indexOf(t).takeIf { it >= 0 }?.let { it to t.length } }.minByOrNull { it.first }
        if (match == null) {
            val limit = before + after
            return Snippet(text.take(limit) + if (text.length > limit) "…" else "", "", "")
        }
        val (start, length) = match
        val from = (start - before).coerceAtLeast(0)
        val end = (start + length + after).coerceAtMost(text.length)
        return Snippet(
            before = (if (from > 0) "…" else "") + text.substring(from, start),
            hit = text.substring(start, start + length),
            after = text.substring(start + length, end) + if (end < text.length) "…" else "",
        )
    }
}
