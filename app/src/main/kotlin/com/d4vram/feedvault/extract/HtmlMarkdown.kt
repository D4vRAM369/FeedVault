package com.d4vram.feedvault.extract

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * HTML de un post (Reddit `[slot=text-body]`, `articleBody` o párrafos de Quora) → el Markdown de [com.d4vram.feedvault.model.Markdown]
 * (D-041). Bloques: p, h1–h6, ul/ol, blockquote, pre. En línea: strong/b, em/i, del/s, code, a, br. El resto se recorre por dentro.
 * Los `* _ ` [ ] \` que ya traía el texto se escapan con `\` para que no cuenten como formato.
 */
object HtmlMarkdown {
    fun convert(root: Element): String = blocks(root).joinToString("") .replace(Regex("\n{3,}"), "\n\n").trim()

    /** Varios bloques sueltos (p. ej. los `<p>` de un mismo contenedor), cada uno convertido y separados por línea en blanco. */
    fun convert(elements: List<Element>): String = elements.joinToString("\n\n") { convert(it) }.replace(Regex("\n{3,}"), "\n\n").trim()

    private val BLOCKS = setOf("p", "div", "ul", "ol", "li", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "figure", "figcaption")

    /** Cada bloque acaba en "\n\n"; el texto suelto entre bloques se agrupa como un párrafo. */
    private fun blocks(parent: Element): List<String> {
        val out = mutableListOf<String>()
        val loose = StringBuilder()
        fun flush() { loose.toString().trim().takeIf { it.isNotEmpty() }?.let { out += it + "\n\n" }; loose.clear() }
        for (node in parent.childNodes()) {
            if (node is Element && node.isMarkdownBlock()) { flush(); out += block(node) } else loose.append(inline(node))
        }
        flush()
        return out
    }

    // Un elemento personalizado (`<devsite-code>` de developer.android.com) lleva guion por norma HTML y suele envolver bloques:
    // tratarlo como texto en línea colapsaba los saltos del `<pre>` que lleva dentro (error #110). No llamarlo `isBlock`: Jsoup ya
    // tiene ese método en `Element` y un miembro gana siempre a una extensión con el mismo nombre.
    private fun Element.isMarkdownBlock() = normalName() in BLOCKS || '-' in normalName()

    private fun block(el: Element): String = when (val tag = el.normalName()) {
        "p" -> inlineChildren(el).trim().let { if (it.isEmpty()) "" else it + "\n\n" }
        "h1", "h2", "h3", "h4", "h5", "h6" -> inlineChildren(el).trim().replace("\n", " ").let { if (it.isEmpty()) "" else "#".repeat(tag[1] - '0') + " " + it + "\n\n" }
        "ul", "ol" -> el.children().filter { it.normalName() == "li" }.mapIndexed { i, li ->
            val marker = if (tag == "ol") "${i + (el.attr("start").toIntOrNull() ?: 1)}. " else "- "
            // ponytail: listas anidadas se aplanan en el mismo nivel; el modelo no tiene sangría.
            marker + blocks(li).joinToString("").trim().replace(Regex("\n+"), " ")
        }.filter { it.isNotBlank() }.joinToString("\n").let { if (it.isEmpty()) "" else it + "\n\n" }
        "blockquote" -> blocks(el).joinToString("").trim().lines().joinToString("\n") { "> $it".trimEnd() }.let { if (it == ">") "" else it + "\n\n" }
        "pre" -> el.wholeText().trimEnd('\n').let { if (it.isBlank()) "" else "```\n$it\n```\n\n" }
        "li" -> "- " + blocks(el).joinToString("").trim() + "\n\n"
        else -> blocks(el).joinToString("") // div, section…: solo contenedores
    }

    private fun inlineChildren(el: Element) = el.childNodes().joinToString("") { inline(it) }

    private fun inline(node: Node): String = when (node) {
        is TextNode -> escape(node.text())
        is Element -> when (node.normalName()) {
            "br" -> "\n"
            "strong", "b" -> wrap("**", inlineChildren(node))
            "em", "i" -> wrap("*", inlineChildren(node))
            "del", "s", "strike" -> wrap("~~", inlineChildren(node))
            "code" -> node.wholeText().let { if (it.isBlank()) it else "`${it.replace("`", "'")}`" }
            "a" -> link(node)
            "img", "script", "style", "svg", "button" -> ""
            else -> inlineChildren(node)
        }
        else -> ""
    }

    /** Marca alrededor del texto, con los espacios de los bordes fuera: `muy<b> importante </b>ya` → `muy **importante** ya`. */
    private fun wrap(mark: String, inner: String): String {
        val core = inner.trim()
        if (core.isEmpty()) return inner
        // Ya marcado con lo mismo (`<b><strong>x</strong></b>`, como pinta X): no duplicar → `****x****`.
        // `*` sobre `**x**` sí se aplica: es cursiva de una negrita.
        if (core.length > 2 * mark.length && core.startsWith(mark) && core.endsWith(mark) && !core.startsWith(mark + "*")) return inner
        return inner.takeWhile { it.isWhitespace() } + mark + core + mark + inner.takeLastWhile { it.isWhitespace() }
    }

    private fun link(a: Element): String {
        val text = inlineChildren(a)
        val href = a.absUrl("href").ifBlank { a.attr("href") }.replace("(", "%28").replace(")", "%29") // un paréntesis cerraría el enlace Markdown
        if (!href.startsWith("http://") && !href.startsWith("https://")) return text
        if (text.isBlank()) return "" // enlace sin texto (imagen, icono): nada que leer; la imagen ya va aparte
        return if (text.trim() == escape(href) || text.trim() == href) href else "[${text.trim()}]($href)"
    }

    private fun escape(text: String) = text.replace(Regex("""([\\`*_\[\]])"""), """\\$1""")
}

/**
 * Como `text()` de Jsoup (espacios del HTML colapsados), pero cada `<br>` sigue siendo un salto de línea.
 * Trabaja sobre una copia: el documento no cambia. U+2028 no es espacio para Jsoup, así que sobrevive al colapso.
 */
internal fun Element.textWithBreaks(): String {
    val copy = clone()
    copy.select("br").forEach { it.after(TextNode(" ")); it.remove() }
    return copy.text().replace(Regex(" ?  ?"), "\n").trim()
}
