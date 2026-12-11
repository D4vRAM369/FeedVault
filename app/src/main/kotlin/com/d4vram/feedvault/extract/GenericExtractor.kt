package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Para cualquier URL: etiquetas OpenGraph y, si no bastan, los párrafos de la página. */
class GenericExtractor(private val client: OkHttpClient) : Extractor {
    override val network = Network.WEB
    override fun canHandle(url: String) = true

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            // Reto anti-bots (Cloudflare «Just a moment…»): no es un error que se arregle reintentando ni un contenido
            // que guardar. Post vacío → PARCIAL con su enlace, sin el texto del reto.
            if (isChallenge(response)) return@use ExtractedPost(Network.fromCanonicalUrl(url), null, null, null, null, null, emptyList(), complete = false)
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            val finalUrl = response.request.url.toString()
            val contentType = response.body.contentType()
            // La red se deduce de la URL pedida: un X que cae aquí sigue siendo X.
            val network = Network.fromCanonicalUrl(url)
            val post = when (contentType?.type) {
                "image" -> direct(network, if (contentType.subtype == "gif") MediaType.GIF else MediaType.IMAGE, finalUrl)
                "video" -> direct(network, MediaType.VIDEO, finalUrl)
                null, "text" -> fromHtml(network, parse(response.body, finalUrl))
                else -> if (contentType.subtype == "xhtml+xml") fromHtml(network, parse(response.body, finalUrl))
                        else throw ExtractionException("Unsupported content type: ${contentType.type}/${contentType.subtype}")
            }
            post.copy(resolvedUrl = finalUrl)
        }
    }

    private fun direct(network: Network, type: MediaType, url: String) =
        ExtractedPost(network, null, null, null, null, null, listOf(ExtractedMedia(type, url)))

    /** Lee como mucho MAX_HTML_BYTES: una página gigante no puede tumbar la app. */
    private fun parse(body: ResponseBody, baseUrl: String): Document {
        val source = body.source()
        source.request(Http.MAX_HTML_BYTES.toLong())
        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, Http.MAX_HTML_BYTES.toLong()))
        return Jsoup.parse(bytes.inputStream(), body.contentType()?.charset()?.name(), baseUrl)
    }

    private fun fromHtml(network: Network, doc: Document): ExtractedPost {
        doc.select(QuoraPageParser.HIDDEN).remove() // un aviso oculto (Quora: «Algo ha fallado») no es el texto del post
        val description = doc.meta("og:description")
        val text = if (description != null && description.length >= 200) description else {
            val paragraphs = (doc.selectFirst("article") ?: doc.body()).select("p")
                .map { it.textWithBreaks() }.filter { it.isNotEmpty() }.joinToString("\n\n")
            // ponytail: el más largo gana; una heurística de «contenido principal» (Readability) si se queda corto.
            if (paragraphs.length > (description?.length ?: 0)) paragraphs else description
        }?.takeUnless(::isPlaceholder)
        val images = doc.select("meta[property=og:image]").map { it.absUrl("content") }
            .filter { it.toHttpUrlOrNull() != null } // fuera data:, ftp:, javascript:…
            .distinct().map { ExtractedMedia(MediaType.IMAGE, it) }
        return ExtractedPost(
            network = network,
            title = (doc.meta("og:title") ?: doc.title().takeIf { it.isNotBlank() })?.takeUnless(::isErrorTitle),
            text = text,
            authorName = doc.meta("author"),
            authorHandle = null,
            publishedAt = doc.meta("article:published_time")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = images,
            // Lo que se ve es un aviso de error o de login, no el post: falta el contenido.
            complete = text != null || images.isNotEmpty(),
        )
    }

    private fun isChallenge(response: okhttp3.Response) =
        response.header("cf-mitigated") == "challenge" || (response.code in setOf(403, 503) && response.header("Server").equals("cloudflare", ignoreCase = true))

    /** Texto de una página de error o de «activa JavaScript» que algunas webs sirven en vez del contenido. */
    private fun isPlaceholder(text: String): Boolean = text.length < 300 && PLACEHOLDERS.any { text.contains(it, ignoreCase = true) }

    private fun Document.meta(key: String): String? =
        selectFirst("meta[property=$key], meta[name=$key]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
}

// ponytail: lista fija de avisos vistos de verdad; se añade uno cuando aparezca otro.
private val PLACEHOLDERS = listOf(
    "Something went wrong. Wait a moment and try again.", // Quora
    "JavaScript is not available.",
    "Please enable JavaScript",
    "You need to enable JavaScript to run this app.",
    "Enable JavaScript and cookies to continue", // Cloudflare
    "Verifying you are human", // Cloudflare
    "Checking your browser", // Cloudflare
)

/** Títulos de páginas de reto o de error que no son el post (y no deben quedar como título guardado). */
internal fun isErrorTitle(title: String): Boolean = title.trim().trimEnd('.', '…').lowercase() in ERROR_TITLES

private val ERROR_TITLES = setOf("just a moment", "attention required! | cloudflare", "access denied", "403 forbidden", "please wait")
