package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Posts y Reels de Instagram por su página de incrustar (`/p/<code>/embed/captioned/`), la que usan los blogs.
 * Sin sesión y con un User-Agent que dice quién es, Instagram la sirve con el JSON del post (`contextJSON`):
 * vídeo con sonido, fotos, carrusel, pie y @usuario. No trae fecha ni nombre visible.
 * Va antes que yt-dlp: no arranca Python y funciona también en `play`. Si falla, sigue yt-dlp y luego el genérico.
 * Las historias no tienen página de incrustar: necesitan sesión.
 */
class InstagramExtractor(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://www.instagram.com",
) : Extractor {
    override val network = Network.INSTAGRAM

    override fun canHandle(url: String) = code(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val code = code(url) ?: throw ExtractionException("Instagram URL without code")
        val request = Request.Builder().url("$baseUrl/p/$code/embed/captioned/")
            .header("User-Agent", ThreadsExtractor.USER_AGENT).build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            response.body.string()
        }
        parseInstagramEmbed(html) ?: throw ExtractionException("Instagram embed without post (private, deleted or login)")
    }

    companion object {
        private val KINDS = setOf("p", "reel", "reels", "tv")

        /** Código del post en instagram.com/p|reel|reels|tv/<code> y /<usuario>/p|reel/<code>. */
        fun code(url: String): String? {
            val u = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
            if (u.host != "instagram.com") return null
            val s = u.pathSegments.filter { it.isNotEmpty() }
            val i = if (s.getOrNull(0) in KINDS) 0 else if (s.getOrNull(1) in KINDS) 1 else return null
            return s.getOrNull(i + 1)
        }
    }
}

/** El post del `contextJSON` de la página de incrustar, o null si Instagram no lo da (privado, borrado, login). */
internal fun parseInstagramEmbed(html: String): ExtractedPost? {
    val quoted = CONTEXT.find(html)?.groupValues?.get(1) ?: return parseEmbedHtml(html)
    // contextJSON es un texto JSON metido como cadena dentro de otro JSON: se desescapa y luego se lee.
    val context = JSONObject(JSONTokener(quoted).nextValue() as String)
    val post = context.optJSONObject("gql_data")?.optJSONObject("shortcode_media") ?: return null
    val children = post.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
    val nodes = if (children != null && children.length() > 0) {
        (0 until children.length()).mapNotNull { children.optJSONObject(it)?.optJSONObject("node") }
    } else listOf(post)
    val media = nodes.mapNotNull(::embedMedia)
    val caption = post.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")
        ?.optJSONObject(0)?.optJSONObject("node")?.optString("text")?.trim()?.ifEmpty { null }
    val handle = post.optJSONObject("owner")?.optString("username")?.ifEmpty { null }
    return ExtractedPost(
        network = Network.INSTAGRAM,
        title = null,
        text = caption,
        authorName = null, // la página de incrustar no lo trae
        authorHandle = handle?.let { "@$it" },
        publishedAt = post.optLong("taken_at_timestamp").takeIf { it > 0 }?.let { it * 1000 },
        media = media,
        // Un vídeo sin video_url (a veces pasa con reels) deja solo la portada: incompleto, para que pruebe yt-dlp.
        complete = media.size == nodes.size && media.zip(nodes).all { (m, n) -> m.type == MediaType.VIDEO || !n.optBoolean("is_video") },
    )
}

/**
 * Foto suelta: desde 2026-12 la página de incrustar trae `contextJSON` null, pero pinta la foto (`img.EmbeddedMediaImage`,
 * la mayor de su srcset) y el pie (`div.Caption`, sin el @usuario de delante ni «View all comments»). Un carrusel o
 * un vídeo solo enseñan aquí la primera foto o la portada: incompleto, para que pruebe yt-dlp.
 */
private fun parseEmbedHtml(html: String): ExtractedPost? {
    val doc = Jsoup.parse(html)
    val img = doc.selectFirst("img.EmbeddedMediaImage") ?: return null
    val src = img.attr("srcset").split(',').map { it.trim().split(' ') }
        .maxByOrNull { it.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0 }?.firstOrNull()
        ?.takeIf { it.startsWith("https://") } ?: img.attr("src").takeIf { it.startsWith("https://") } ?: return null
    val caption = doc.selectFirst("div.Caption")?.apply { select("a.CaptionUsername, div.CaptionComments").remove() }
    val handle = doc.selectFirst(".UsernameText, a.CaptionUsername")?.text()?.trim()?.ifEmpty { null }
    return ExtractedPost(
        network = Network.INSTAGRAM,
        title = null,
        text = caption?.let(::plainText)?.trim()?.ifEmpty { null },
        authorName = null,
        authorHandle = handle?.let { "@$it" },
        publishedAt = null,
        media = listOf(ExtractedMedia(MediaType.IMAGE, src)),
        complete = "\"isSidecar\":true" !in html && doc.selectFirst("[class*=Video]") == null,
    )
}

/** Texto de un nodo con los `<br>` como saltos de línea (Jsoup `text()` los aplana). */
private fun plainText(node: Node): String = when (node) {
    is TextNode -> node.wholeText
    is Element -> if (node.tagName() == "br") "\n" else node.childNodes().joinToString("") { plainText(it) }
    else -> ""
}

private fun embedMedia(node: JSONObject): ExtractedMedia? {
    val size = node.optJSONObject("dimensions")
    val w = size?.optInt("width")?.takeIf { it > 0 }
    val h = size?.optInt("height")?.takeIf { it > 0 }
    val video = node.optString("video_url").takeIf { node.optBoolean("is_video") && it.startsWith("https://") }
    if (video != null) return ExtractedMedia(MediaType.VIDEO, video, w, h)
    val image = node.optString("display_url").takeIf { it.startsWith("https://") } ?: return null
    return ExtractedMedia(MediaType.IMAGE, image, w, h)
}

private val CONTEXT = Regex(""""contextJSON":("(?:[^"\\]|\\.)*")""")
