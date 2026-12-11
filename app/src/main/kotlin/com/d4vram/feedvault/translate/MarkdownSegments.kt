package com.d4vram.feedvault.translate

import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.model.Markdown.Block

/**
 * El motor traduce texto plano. Esto parte el Markdown del post en bloques, saca el texto de cada uno y,
 * con la traducción, vuelve a montar el Markdown con la misma estructura (títulos, listas, citas).
 * Los bloques de código no se traducen.
 * ponytail: el texto traducido pierde negritas y enlaces en línea (el original los conserva);
 * conservarlos exigiría alinear palabras entre idiomas.
 */
object MarkdownSegments {
    /** Textos a traducir, en orden. */
    fun texts(markdown: String): List<String> =
        Markdown.blocks(markdown).mapNotNull { if (it is Block.Code) null else Markdown.inline(it.textOf()).text }

    /** Markdown con [translated] (uno por cada texto de [texts], en el mismo orden) en lugar del original. */
    fun rebuild(markdown: String, translated: List<String>): String {
        val queue = ArrayDeque(translated)
        return Markdown.blocks(markdown).joinToString("\n\n") { b ->
            if (b is Block.Code) return@joinToString "```\n${b.text}\n```"
            val t = queue.removeFirstOrNull() ?: Markdown.inline(b.textOf()).text
            when (b) {
                is Block.Heading -> "#".repeat(b.level) + " " + t
                is Block.Bullet -> "- $t"
                is Block.Numbered -> "${b.number}. $t"
                is Block.Quote -> t.lines().joinToString("\n") { "> $it" }
                else -> t
            }
        }
    }

    private fun Block.textOf() = when (this) {
        is Block.Heading -> text
        is Block.Paragraph -> text
        is Block.Bullet -> text
        is Block.Numbered -> text
        is Block.Quote -> text
        is Block.Code -> text
    }
}
