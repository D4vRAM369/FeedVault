package com.d4vram.feedvault.extract

/**
 * Restos de la interfaz de la red que se cuelan en el texto al leer una página («View all 62 comments»,
 * «Add a comment…», «1,234 likes», «Ver traducción»). Solo se quita una línea si es **entera** uno de esos botones
 * o contadores: «¡Te leo en comentarios!» es del autor y se queda.
 * ponytail: lista fija en inglés y español; añadir frases cuando aparezca otra en un post real.
 */
object UiChrome {
    private val LINE = Regex(
        """^(""" +
            """view (all )?[\d.,]+\s*[km]? comments?|view (more )?(comments?|replies)|""" +
            """ver (los |las )?(\d[\d.,]*\s*[km]? )?(comentarios?|respuestas)|ver más (comentarios|respuestas)|""" +
            """(add|write|post) a comment|(añade|agrega|escribe) un comentario|""" +
            """load more comments|cargar más comentarios|""" +
            """[\d.,]+\s*[km]?\s*(likes?|me gusta)|""" +
            """(see|show) (more|translation)|(ver|mostrar) (más|traducción)|""" +
            """reply|responder|log in to (see|view) more|inicia sesión para ver más""" +
            """)\s*(\.\.\.|…)?$""",
        RegexOption.IGNORE_CASE,
    )

    fun strip(text: String?): String? = text
        ?.lines()?.filterNot { LINE.matches(it.trim()) }?.joinToString("\n")
        ?.replace(Regex("\n{3,}"), "\n\n")?.trim()?.ifEmpty { null }
}
