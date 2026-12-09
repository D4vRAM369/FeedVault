package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.time.OffsetDateTime
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Lee un post de Reddit del HTML que ya pintó el WebView de «Completar desde Reddit» (captura asistida, D-015).
 * No hace red: solo el DOM que el usuario tiene delante. El elemento `<shreddit-post>` lleva título, autor,
 * fecha y tipo en atributos; el texto va en `[slot=text-body]`. Si Reddit cambia el HTML, quedan las meta og:.
 */
object RedditPageParser {
    fun parse(html: String): ExtractedPost {
        val doc = Jsoup.parse(html)
        val post = doc.selectFirst("shreddit-post")
        val title = post?.attr("post-title")?.ifBlank { null } ?: doc.meta("og:title")
            ?: throw ExtractionException("No Reddit post on the page")
        val media = post?.let(::media).orEmpty().ifEmpty { listOfNotNull(doc.meta("og:image")?.let { ExtractedMedia(MediaType.IMAGE, fullImage(it)) }) }
        return ExtractedPost(
            network = Network.REDDIT,
            title = title,
            text = post?.selectFirst("[slot=text-body]")?.let(::text),
            authorName = null,
            authorHandle = post?.attr("author")?.ifBlank { null }?.let { "u/$it" },
            // «2026-11-30T18:04:05.000000+0000»: ISO salvo el desfase sin dos puntos.
            publishedAt = post?.attr("created-timestamp")?.replace(Regex("([+-]\\d\\d)(\\d\\d)$"), "$1:$2")
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = media,
            resolvedUrl = post?.attr("permalink")?.ifBlank { null }?.let { "https://www.reddit.com$it" },
            complete = post != null,
            // ponytail: marcado de shreddit visto en su documentación pública, no en una captura; si sale vacío, mirar capture-last.html.
            flair = RedditExtractor.flair(post?.selectFirst("shreddit-post-flair")?.text()),
        )
    }

    /** Párrafos separados por una línea en blanco, como en el original. */
    private fun text(body: Element): String? {
        val blocks = body.select("p, li, blockquote, pre, h1, h2, h3")
        // Solo los de fuera: un <p> dentro de un <li> ya va en el texto del <li>.
        return blocks.filter { block -> block.parents().none { it in blocks } }
            .map { (if (it.tagName() == "li") "• " else "") + it.wholeText().trim() }.filter { it.isNotBlank() && it != "• " }
            .ifEmpty { listOf(body.wholeText().trim()) }
            .joinToString("\n\n").ifBlank { null }
    }

    private fun media(post: Element): List<ExtractedMedia> {
        post.selectFirst("shreddit-player-2, shreddit-player")?.let { player -> video(player, post)?.let { return listOf(it) } }
        val gallery = post.select("gallery-carousel img").mapNotNull { it.imageUrl() }.distinct()
        if (gallery.isNotEmpty()) return gallery.map { ExtractedMedia(MediaType.IMAGE, fullImage(it)) }
        val image = post.selectFirst("img#post-image, [slot=post-media-container] img")?.imageUrl() ?: return emptyList()
        val type = if (image.substringBefore('?').endsWith(".gif")) MediaType.GIF else MediaType.IMAGE
        return listOf(ExtractedMedia(type, fullImage(image)))
    }

    /**
     * El mp4 «empaquetado» de `packaged-media-json` ya trae el audio: el de más calidad hasta 720p.
     * Si no está, el vídeo DASH de v.redd.it con sus pistas de audio candidatas, como en el extractor.
     */
    private fun video(player: Element, post: Element): ExtractedMedia? {
        val packaged = runCatching {
            val permutations = JSONObject(player.attr("packaged-media-json")).getJSONObject("playbackMp4s").getJSONArray("permutations")
            (0 until permutations.length()).map { permutations.getJSONObject(it).getJSONObject("source") }
                .map { Triple(it.getString("url"), it.optJSONObject("dimensions")?.optInt("width"), it.optJSONObject("dimensions")?.optInt("height") ?: 0) }
                .sortedByDescending { it.third }.firstOrNull { it.third <= 720 }
        }.getOrNull()
        if (packaged != null) return ExtractedMedia(MediaType.VIDEO, packaged.first, packaged.second, packaged.third)
        val id = (post.attr("content-href").toHttpUrlOrNull() ?: player.attr("src").toHttpUrlOrNull())
            ?.takeIf { it.host == "v.redd.it" }?.pathSegments?.firstOrNull()?.ifBlank { null } ?: return null
        val url = "https://v.redd.it/$id/DASH_720.mp4"
        return ExtractedMedia(MediaType.VIDEO, url, audioUrls = RedditExtractor.audioUrls(url))
    }

    private fun Element.imageUrl(): String? = listOf("src", "data-lazy-src").map { attr(it) }.firstOrNull { it.startsWith("https://") }

    /** `preview.redd.it/x.jpg?width=640&…` es una miniatura: el original está en `i.redd.it/x.jpg`. */
    private fun fullImage(url: String): String {
        val u = url.toHttpUrlOrNull() ?: return url
        return if (u.host == "preview.redd.it") "https://i.redd.it/${u.pathSegments.last().substringAfterLast('-')}" else url
    }

    private fun org.jsoup.nodes.Document.meta(property: String) = selectFirst("meta[property=$property]")?.attr("content")?.ifBlank { null }
}
