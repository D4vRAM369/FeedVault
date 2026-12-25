package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.time.OffsetDateTime
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/**
 * Lee un post de Reddit del HTML que ya pintó el WebView de «Completar desde Reddit» (captura asistida, D-015).
 * No hace red: solo el DOM que el usuario tiene delante. El elemento `<shreddit-post>` lleva título, autor,
 * fecha y tipo en atributos; el texto va en `[slot=text-body]`. Si Reddit cambia el HTML, quedan las meta og:.
 * A algunas visitas Reddit les sirve la página «Lite», sin `<shreddit-post>` ni og:: el post es
 * `<article data-post-lite>` y sus datos van en el JSON de `data-faceplate-tracking-context`.
 */
object RedditPageParser {
    fun parse(html: String): ExtractedPost {
        val doc = Jsoup.parse(html, "https://www.reddit.com/") // base para los enlaces relativos del texto (/r/…, /u/…)
        val classic = doc.selectFirst("shreddit-post")
        val lite = if (classic == null) doc.selectFirst("article[data-post-lite]") else null
        val post = classic ?: lite
        val info = lite?.let { runCatching { JSONObject(it.attr("data-faceplate-tracking-context")).optJSONObject("post") }.getOrNull() }
        val title = post?.attr("post-title")?.ifBlank { null }
            ?: info?.optString("title")?.ifBlank { null } ?: lite?.selectFirst("h1[slot=title]")?.text()?.ifBlank { null }
            ?: doc.meta("og:title")
            ?: throw ExtractionException("No Reddit post on the page")
        // Lite: el cuerpo exacto, sin el botón «Leer más» que va dentro del mismo slot.
        val body = lite?.selectFirst("[property=schema:articleBody]") ?: post?.selectFirst("[slot=text-body]")
        val lostPhoto = body?.select("figure img").orEmpty().any { it.imageUrl() == null }
        val top = post?.let(::media).orEmpty()
        val media = (top + body?.let { inlinePhotos(it, top.size) }.orEmpty()).ifEmpty { listOfNotNull(doc.meta("og:image")?.let { ExtractedMedia(MediaType.IMAGE, fullImage(it)) }) }
        return ExtractedPost(
            network = Network.REDDIT,
            title = title,
            text = body?.let(::text),
            authorName = null,
            authorHandle = (post?.attr("author")?.ifBlank { null }
                ?: lite?.selectFirst("a[data-nameplate-type=DISPLAY_NAME]")?.text()?.removePrefix("u/")?.ifBlank { null })?.let { "u/$it" },
            // «2026-11-30T18:04:05.000000+0000»: ISO salvo el desfase sin dos puntos.
            publishedAt = post?.attr("created-timestamp")?.replace(Regex("([+-]\\d\\d)(\\d\\d)$"), "$1:$2")
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                ?: info?.optLong("created_timestamp")?.takeIf { it > 0 },
            media = media,
            resolvedUrl = post?.attr("permalink")?.ifBlank { null }?.let { "https://www.reddit.com$it" } ?: info?.optString("url")?.ifBlank { null },
            // Lite con foto o vídeo que no se ha sabido leer: PARCIAL, para no darlo por bueno sin su medio.
            complete = !lostPhoto && (classic != null || (lite != null && (info?.optString("type") == "text" || media.isNotEmpty()))),
            // ponytail: marcado de shreddit visto en su documentación pública, no en una captura; si sale vacío, mirar capture-last.html.
            flair = RedditExtractor.flair(post?.selectFirst("shreddit-post-flair")?.text()),
        )
    }

    /** El texto con su formato (negritas, enlaces, listas, citas…) en Markdown (D-041). */
    private fun text(body: Element): String? = HtmlMarkdown.convert(body).ifBlank { null }

    /**
     * Fotos entre los párrafos: cada una deja «📷 N» en su propia línea (InlineMedia) y el lector la pinta ahí.
     * N sigue la cuenta tras los [before] medios de arriba. Emojis e iconos vienen de otros servidores: no cuentan.
     */
    private fun inlinePhotos(body: Element, before: Int): List<ExtractedMedia> = buildList {
        for (img in body.select("img")) {
            val url = img.imageUrl()?.takeIf { it.toHttpUrlOrNull()?.host?.endsWith(".redd.it") == true } ?: continue
            add(image(url))
            img.closest("a")?.unwrap() // la foto enlaza a sí misma: la marca no puede quedar dentro de un enlace
            img.before(Element("br")).after(Element("br")).replaceWith(TextNode("📷 ${before + size}"))
        }
    }

    private fun media(post: Element): List<ExtractedMedia> {
        post.selectFirst("shreddit-player-2, shreddit-player")?.let { player -> video(player, post)?.let { return listOf(it) } }
        val gallery = post.select("gallery-carousel img").mapNotNull { it.imageUrl() }.distinct()
        if (gallery.isNotEmpty()) return gallery.map(::image)
        return listOfNotNull(post.selectFirst("img#post-image, [slot=post-media-container] img")?.imageUrl()?.let(::image))
    }

    private fun image(url: String) =
        ExtractedMedia(if (url.substringBefore('?').endsWith(".gif")) MediaType.GIF else MediaType.IMAGE, fullImage(url))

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
