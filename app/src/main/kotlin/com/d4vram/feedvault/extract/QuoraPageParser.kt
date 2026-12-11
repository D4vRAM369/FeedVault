package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.model.Network
import java.time.OffsetDateTime
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Lee una pregunta o una respuesta de Quora de la página ya pintada en la captura visible (D-027). No hace red.
 * Quora describe la página con datos estructurados (`<script type="application/ld+json">`, tipo `QAPage`):
 * la pregunta y sus respuestas con texto, autor y fecha. Del enlace `/<pregunta>/answer/<autor>` sale cuál es la respuesta.
 */
object QuoraPageParser {
    fun parse(html: String, url: String): ExtractedPost {
        val doc = Jsoup.parse(html, url).apply { select(BANNER).remove(); select(HIDDEN).remove() } // ni el banner de cookies ni lo oculto son el post
        val question = qaPages(doc).firstNotNullOfOrNull { it.optJSONObject("mainEntity") }
            ?: return publication(doc) // una publicación (de un perfil o un espacio), no una pregunta
        val questionText = question.optString("name").trim().ifBlank { null }
        val answers = question.answers()
        val slug = answerSlug(url)
        val answer = slug?.let { s ->
            answers.firstOrNull { a ->
                a.optString("url").trimEnd('/').endsWith("/answer/$s", ignoreCase = true) ||
                    a.optJSONObject("author")?.optString("url")?.trimEnd('/')?.endsWith("/profile/$s", ignoreCase = true) == true
            } ?: answers.singleOrNull()
        }
        // Enlace a una respuesta que no está en la página: se guarda la pregunta y el post queda PARCIAL.
        val author = (answer ?: question).optJSONObject("author")
        val ldBody = (answer ?: question).optString("text").let(::markdown)
        val ldPlain = ldBody?.let(Markdown::plain)
        // Si la página muestra esa misma respuesta más larga (desplegada), manda la página. Se coteja el texto sin marcas.
        val body = answer?.let { mainBlock(doc) }?.takeIf { ldPlain != null && ldPlain.take(40) in it.plain && it.plain.length > ldPlain.length }?.text ?: ldBody
        return ExtractedPost(
            network = Network.QUORA,
            title = questionText,
            text = body,
            authorName = author?.optString("name")?.trim()?.ifBlank { null },
            authorHandle = null, // Quora no tiene @usuario: el perfil es /profile/Nombre-Apellido
            publishedAt = (answer ?: question).optString("dateCreated").ifBlank { null }
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = if (answer != null) images(answer.optString("text"), doc, body) else emptyList(),
            complete = slug == null || answer != null,
        )
    }

    /**
     * Publicación de Quora: su JSON-LD de artículo (`articleBody`) si lo hay; si no, la vista previa (og:title,
     * og:description, og:image), marcada como incompleta. Una página de reto o error no tiene nada de eso y falla.
     */
    private fun publication(doc: Document): ExtractedPost {
        // Reto de Cloudflare o página de error: nada de lo que hay es el post.
        if (isErrorTitle(doc.title())) throw ExtractionException("No Quora question on the page")
        val article = ldObjects(doc).firstOrNull { it.optString("@type") in ARTICLE_TYPES && it.optString("articleBody").isNotBlank() }
        // Tras hidratar la página, Quora puede quitar las og: del DOM: queda el <title> («Título - Quora»).
        val title = (article?.optString("headline") ?: doc.meta("og:title") ?: doc.title().removeSuffix(" - Quora"))
            ?.trim()?.ifBlank { null }?.takeUnless(::isErrorTitle)
        val preview = doc.meta("og:description")
        val start = preview?.removeSuffix("...")?.removeSuffix("…")?.trim()?.take(30)
        val block = when {
            article != null -> null
            // Con vista previa: el bloque de párrafos más largo, solo si empieza como ella (que viene recortada).
            start != null -> mainBlock(doc)?.takeIf { start in it.plain && it.plain.length > preview.length }
            // Sin ninguna og: (página ya hidratada por el WebView): el bloque más largo, sin nada con qué cotejarlo.
            // ponytail: en una publicación solo de imagen sin og: podría coger un comentario; cotejar con el <title> si pasa.
            doc.selectFirst("meta[property^=og:]") == null -> mainBlock(doc)
            // Con og: pero sin descripción: la publicación no tiene texto (solo imagen); el bloque más largo sería un comentario.
            else -> null
        }
        val text = article?.optString("articleBody")?.let(::markdown) ?: block?.text ?: preview
        val ogImage = listOfNotNull(doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { "main-qimg" in it }).map(::fullSize)
        val images = block?.images.orEmpty().ifEmpty { ogImage }
        if (title == null && text == null && images.isEmpty()) throw ExtractionException("No Quora question on the page")
        return ExtractedPost(
            network = Network.QUORA,
            title = title,
            text = text,
            authorName = article?.optJSONObject("author")?.optString("name")?.trim()?.ifBlank { null },
            authorHandle = null,
            publishedAt = article?.optString("datePublished")?.ifBlank { null }
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = images.map { ExtractedMedia(MediaType.IMAGE, it) },
            complete = article != null || block != null || preview == null, // la og:description sale recortada; sin ella no hay texto que recortar
        )
    }

    private fun Document.meta(key: String) = selectFirst("meta[property=$key], meta[name=$key]")?.attr("content")?.trim()?.ifBlank { null }

    /** Todos los objetos `QAPage` de los ld+json (sueltos, en lista o dentro de `@graph`). */
    private fun qaPages(doc: Document): List<JSONObject> = ldObjects(doc).filter { it.optString("@type") == "QAPage" }

    private fun ldObjects(doc: Document): List<JSONObject> = doc.select("script[type=application/ld+json]").flatMap { script ->
        val parsed = runCatching { JSONArray("[${script.data()}]").get(0) }.getOrNull()
        val items = when (parsed) {
            is JSONArray -> parsed.objects()
            is JSONObject -> parsed.optJSONArray("@graph")?.objects() ?: listOf(parsed)
            else -> emptyList()
        }
        items
    }

    private fun JSONObject.answers(): List<JSONObject> = listOfNotNull(opt("acceptedAnswer"), opt("suggestedAnswer")).flatMap {
        when (it) {
            is JSONArray -> it.objects()
            is JSONObject -> listOf(it)
            else -> emptyList()
        }
    }

    /**
     * Imágenes de la respuesta: las `<img>` de su texto si viene en HTML; si no, las del bloque de la página que
     * contiene esa respuesta; si no, la imagen de la página (og:image) si es de Quora. Siempre a tamaño completo.
     */
    private fun images(answerText: String, doc: Document, body: String?): List<ExtractedMedia> {
        val inText = Jsoup.parse(answerText, doc.location()).select("img[src]").map { it.absUrl("src") }
        val start = body?.let(Markdown::plain)?.take(40)
        val inPage = mainBlock(doc)?.takeIf { start != null && start in it.plain }?.images.orEmpty()
        val urls = inText.ifEmpty { inPage }.ifEmpty { listOfNotNull(doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { "main-qimg" in it }) }
        return urls.filter { it.toHttpUrlOrNull() != null }.map(::fullSize).distinct().map { ExtractedMedia(MediaType.IMAGE, it) }
    }

    /** `text` en Markdown para guardar; `plain` sin marcas, para cotejar con la vista previa o el JSON-LD. */
    private class Block(val text: String, val plain: String, val images: List<String>)

    /**
     * El contenido que se ve: los párrafos agrupados por su contenedor, y gana el que más texto suma.
     * ponytail: heurística sin clases de Quora (cambian); si coge otra cosa, mirar `capture-last.html` en la Dev.
     */
    private fun mainBlock(doc: Document): Block? {
        val best = doc.select("p").groupBy { it.parent() }.maxByOrNull { (_, ps) -> ps.sumOf { it.text().length } } ?: return null
        val plain = best.value.map { it.textWithBreaks() }.filter { it.isNotEmpty() }.joinToString("\n\n").ifBlank { return null }
        val text = HtmlMarkdown.convert(best.value).ifBlank { plain }
        val area = best.key?.parent() ?: best.key
        val images = area?.select("img")?.mapNotNull { img -> (img.absUrl("src").takeIf { "main-qimg" in it } ?: img.absUrl("data-src").takeIf { "main-qimg" in it }) }
            .orEmpty().map(::fullSize).distinct()
        return Block(text, plain, images)
    }

    /** `main-qimg-<id>-lq` (versión borrosa de carga) → `main-qimg-<id>`, la de tamaño completo. */
    private fun fullSize(url: String) = url.replace(Regex("""-(lq|pjlq)(?=$|[?.])"""), "")

    /** El texto puede venir en HTML: se pasa a Markdown con su formato (D-041). Si ya es texto plano, tal cual. */
    private fun markdown(text: String): String? {
        if ('<' !in text) return text.trim().ifBlank { null }
        return HtmlMarkdown.convert(Jsoup.parse(text, "https://www.quora.com/").body()).ifBlank { null }
    }

    /** `quora.com/<pregunta>/answer/<autor>` → `<autor>`. */
    private fun answerSlug(url: String): String? =
        url.toHttpUrlOrNull()?.pathSegments?.let { s -> s.indexOf("answer").takeIf { it >= 0 }?.let { s.getOrNull(it + 1) } }?.ifBlank { null }

    /** Lo que la página no enseña: Quora deja ahí su aviso «Algo ha fallado» (`#staticError`) aunque el post cargue bien. */
    internal const val HIDDEN = "[style*=display: none], [style*=display:none], [hidden]"

    private const val BANNER = "#onetrust-consent-sdk, [id*=onetrust], [role=dialog], [aria-modal=true]"

    private val ARTICLE_TYPES = setOf("Article", "SocialMediaPosting", "DiscussionForumPosting", "BlogPosting", "NewsArticle")

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}
