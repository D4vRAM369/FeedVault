package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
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
        val doc = Jsoup.parse(html, url)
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
        val body = (answer ?: question).optString("text").let(::plainText)
        return ExtractedPost(
            network = Network.QUORA,
            title = questionText,
            text = body,
            authorName = author?.optString("name")?.trim()?.ifBlank { null },
            authorHandle = null, // Quora no tiene @usuario: el perfil es /profile/Nombre-Apellido
            publishedAt = (answer ?: question).optString("dateCreated").ifBlank { null }
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = if (answer != null) images(answer.optString("text"), doc) else emptyList(),
            complete = slug == null || answer != null,
        )
    }

    /**
     * Publicación de Quora: su JSON-LD de artículo (`articleBody`) si lo hay; si no, la vista previa (og:title,
     * og:description, og:image), marcada como incompleta. Una página de reto o error no tiene nada de eso y falla.
     */
    private fun publication(doc: Document): ExtractedPost {
        val article = ldObjects(doc).firstOrNull { it.optString("@type") in ARTICLE_TYPES && it.optString("articleBody").isNotBlank() }
        val title = (article?.optString("headline") ?: doc.meta("og:title"))?.trim()?.ifBlank { null }?.takeUnless(::isErrorTitle)
        val text = article?.optString("articleBody")?.let(::plainText) ?: doc.meta("og:description")
        if (title == null && text == null) throw ExtractionException("No Quora question on the page")
        val image = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { "main-qimg" in it }
        return ExtractedPost(
            network = Network.QUORA,
            title = title,
            text = text,
            authorName = article?.optJSONObject("author")?.optString("name")?.trim()?.ifBlank { null },
            authorHandle = null,
            publishedAt = article?.optString("datePublished")?.ifBlank { null }
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = listOfNotNull(image).map { ExtractedMedia(MediaType.IMAGE, it) },
            complete = article != null, // la og:description sale recortada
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

    /** Imágenes de la respuesta: las `<img>` de su texto si viene en HTML; si no, la imagen de la página (og:image) si es de Quora. */
    private fun images(answerText: String, doc: Document): List<ExtractedMedia> {
        val inText = Jsoup.parse(answerText, doc.location()).select("img[src]").map { it.absUrl("src") }
        val urls = inText.ifEmpty { listOfNotNull(doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { "main-qimg" in it }) }
        return urls.filter { it.toHttpUrlOrNull() != null }.distinct().map { ExtractedMedia(MediaType.IMAGE, it) }
    }

    /** El texto puede venir en HTML: párrafos separados por línea en blanco, sin etiquetas. */
    private fun plainText(text: String): String? {
        if ('<' !in text) return text.trim().ifBlank { null }
        val body = Jsoup.parse(text).body()
        val blocks = body.select("p, li").map { it.text().trim() }.filter { it.isNotEmpty() }
        return (if (blocks.isEmpty()) body.text() else blocks.joinToString("\n\n")).trim().ifBlank { null }
    }

    /** `quora.com/<pregunta>/answer/<autor>` → `<autor>`. */
    private fun answerSlug(url: String): String? =
        url.toHttpUrlOrNull()?.pathSegments?.let { s -> s.indexOf("answer").takeIf { it >= 0 }?.let { s.getOrNull(it + 1) } }?.ifBlank { null }

    private val ARTICLE_TYPES = setOf("Article", "SocialMediaPosting", "DiscussionForumPosting", "BlogPosting", "NewsArticle")

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}
