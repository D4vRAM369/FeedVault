package com.d4vram.feedvault.model

/**
 * Vuelve a encontrar un subrayado en el texto del lector. El subrayado guarda el texto seleccionado tal como lo copió
 * la selección de Compose, que junta varios bloques (párrafos, viñetas «•») con saltos de línea o espacios. Por eso se
 * compara sin espacios: lo que importa son las letras, no cómo se unieron los trozos.
 */
object HighlightMatch {
    /**
     * [segments]: los trozos de texto seleccionables, en el orden de la pantalla (una viñeta es su «•» y luego su texto).
     * Devuelve, por cada trozo, los rangos (índices de ese trozo) de cada subrayado encontrado, con su id.
     * ponytail: solo la primera aparición; si una frase se repite en el post, se marca la primera.
     */
    fun locate(segments: List<String>, quotes: List<Pair<Long, String>>): List<List<Pair<IntRange, Long>>> {
        val letters = StringBuilder()
        val origin = ArrayList<Long>() // (trozo shl 32) or índice dentro del trozo, por cada letra de [letters]
        segments.forEachIndexed { s, text ->
            text.forEachIndexed { i, c -> if (!c.isWhitespace()) { letters.append(c); origin += (s.toLong() shl 32) or i.toLong() } }
        }
        val result = List(segments.size) { mutableListOf<Pair<IntRange, Long>>() }
        for ((id, quote) in quotes) {
            val needle = quote.filterNot(Char::isWhitespace)
            if (needle.isEmpty()) continue
            val at = letters.indexOf(needle)
            if (at < 0) continue
            (at until at + needle.length).groupBy({ (origin[it] shr 32).toInt() }, { origin[it].toInt() }).forEach { (s, idx) ->
                result[s] += idx.min()..idx.max() to id
            }
        }
        return result
    }

    /** Posición del subrayado en [text] (para ordenarlos como en el post); los que no aparecen, al final. */
    fun order(text: String, quote: String): Int =
        locate(listOf(text), listOf(0L to quote)).first().firstOrNull()?.first?.first ?: Int.MAX_VALUE
}
