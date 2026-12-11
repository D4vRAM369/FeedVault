package com.d4vram.feedvault.extract

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Texto completo de un tuit desde la página de x.com ya pintada (captura visible, D-015). El CDN de embeds corta
 * los tuits largos (`note_tweet`) en ~280 caracteres; la página del tuit los enseña enteros. Solo el texto:
 * fotos y vídeo siguen viniendo del CDN, que da el mp4 (la página solo tiene un `blob:`).
 */
object XPageParser {
    /**
     * Web de escritorio: el tuit abierto es el `article` con `tabindex="-1"` (encima pueden ir los tuits a los que
     * responde). Web móvil (la que recibe el WebView desde 2026-12): sin `data-testid`, pero el tuit abierto va entero
     * en un `<h1 class="sr-only">Nombre en X: "texto"</h1>` para lectores de pantalla.
     */
    fun text(html: String): String? {
        val doc = Jsoup.parse(html)
        val article = doc.selectFirst("article[tabindex=-1]") ?: doc.selectFirst("article")
        article?.selectFirst("[data-testid=tweetText]")?.let { return plain(it).trim().ifEmpty { null } }
        return doc.select("h1").map { it.wholeText() }.firstNotNullOfOrNull(::fromHeading)
    }

    /** `Nombre en X: "texto"` / `Name on X: "text"` → `texto`. Las comillas de dentro del texto se quedan. */
    internal fun fromHeading(heading: String): String? {
        val start = heading.indexOf(HEADING_MARK).takeIf { it >= 0 } ?: return null
        return heading.substring(start + HEADING_MARK.length).trim().removeSuffix("\"").trim().ifEmpty { null }
    }

    /** Lo que separa el nombre del texto en el `h1`, igual en todos los idiomas. */
    const val HEADING_MARK = "X: \""

    /** Respeta los saltos de línea (X los pinta con `white-space: pre-wrap`), los emojis (`img alt`) y los enlaces. */
    private fun plain(node: Node): String = when (node) {
        is TextNode -> node.wholeText
        is Element -> when {
            node.tagName() == "br" -> "\n"
            node.tagName() == "img" -> node.attr("alt")
            // Enlace externo: X enseña la dirección recortada («github.com/usuario/re…»); el t.co lleva al sitio entero.
            node.tagName() == "a" && node.attr("href").startsWith("https://t.co/") && node.text().endsWith("…") -> node.attr("href")
            else -> node.childNodes().joinToString("") { plain(it) }
        }
        else -> ""
    }
}
