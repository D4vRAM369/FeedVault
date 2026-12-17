package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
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

    /**
     * Artículo de X entero desde la página del tuit (sin sesión, X lo pinta ahí; `/i/article/` pide login).
     * X marca sus partes con `data-article-part` (title, cover, byline, body), más estable que sus clases CSS.
     * null si no es un artículo o si el cuerpo aún no se ha pintado (así la captura no guarda a medias).
     * Texto: el tuit + `## título` + el cuerpo en Markdown (R1). Medios: portada, fotos y vídeos mp4, en su orden.
     */
    /** [tweetText]: el texto del tuit ya guardado (CDN), por si la página no lo trae en su `h1` (en un artículo, el `h1` es el título). */
    fun article(html: String, tweetText: String? = null): ExtractedPost? {
        val doc = Jsoup.parse(html)
        val body = doc.selectFirst("[data-article-part=body]")?.takeIf { it.text().isNotBlank() } ?: return null
        // Emojis: X los pinta como <img alt="🔥">; HtmlMarkdown ignora las imágenes, así que pasan a texto antes.
        // Decoración del reproductor (duración «00:15»…): oculta a los lectores de pantalla, sobra en el texto.
        body.select("[aria-hidden=true]").remove()
        body.select("img[src*=/emoji/]").forEach { it.replaceWith(TextNode(it.attr("alt"))) }
        val title = doc.selectFirst("[data-article-part=title]")?.text()?.trim()?.ifEmpty { null }
        val media = doc.select("[data-article-part=cover] img").mapNotNull(::mediaOf).toMutableList()
        // Cada foto o vídeo del cuerpo deja una marca «📷 N» / «🎬 N» en su sitio (InlineMedia): el lector lo pinta ahí.
        for (el in body.select("img, video")) {
            val m = mediaOf(el) ?: continue
            media += m
            el.replaceWith(Element("p").text((if (m.type == MediaType.VIDEO) "🎬 " else "📷 ") + media.size))
        }
        val text = listOfNotNull(text(html) ?: tweetText?.ifBlank { null }, title?.let { "## $it" }, HtmlMarkdown.convert(body).ifBlank { null }).joinToString("\n\n")
        return ExtractedPost(Network.X, title, text, null, null, null, media)
    }

    private val NAME = Regex("name=[^&]+")

    /** Solo fotos y vídeos del artículo; el avatar (profile_images) y las miniaturas de vídeo (amplify_video_thumb) no. */
    private fun mediaOf(el: Element): ExtractedMedia? {
        val src = el.attr("src")
        return when {
            el.tagName() == "img" && src.startsWith("https://pbs.twimg.com/media/") -> ExtractedMedia(MediaType.IMAGE, src.replace(NAME, "name=orig"))
            el.tagName() == "video" && src.startsWith("https://video.twimg.com/") && ".mp4" in src -> {
                // La página no da medidas; la URL sí (`/vid/avc1/1920x1080/`). Sin ellas el visor lo trataría como vertical.
                val size = SIZE.find(src)?.groupValues
                ExtractedMedia(MediaType.VIDEO, src, size?.get(1)?.toInt(), size?.get(2)?.toInt())
            }
            else -> null
        }
    }

    private val SIZE = Regex("""/(\d{2,5})x(\d{2,5})/""")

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
