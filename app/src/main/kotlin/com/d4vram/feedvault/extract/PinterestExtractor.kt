package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.parser.Parser

/**
 * Pins de Pinterest por la API pública de sus widgets (la que usan los pines incrustados en otras webs), sin cuenta.
 * Pin de una imagen: la API solo da hasta 564 px; se prueba `originals/` y, si Pinterest lo niega (403 en muchas),
 * `736x/`, que existe siempre. Pin de varias páginas (story pin): la imagen original o el vídeo de cada página.
 * Enlace corto `pin.it`: se siguen las redirecciones hasta el pin.
 */
class PinterestExtractor(
    private val client: OkHttpClient,
    private val apiBase: String = "https://widgets.pinterest.com",
) : Extractor {
    override val network = Network.PINTEREST

    override fun canHandle(url: String): Boolean {
        val host = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull()?.host ?: return false
        return host == "pin.it" || pinId(url) != null
    }

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val resolved = if (pinId(url) == null) resolveShortLink(url) else null
        val id = pinId(resolved ?: url) ?: throw ExtractionException("Not a pin URL")
        val pin = getJson("$apiBase/v3/pidgets/pins/info/?pin_ids=$id").optJSONArray("data")?.optJSONObject(0)
            ?: throw ExtractionException("Pin unavailable")
        val story = pin.optJSONObject("story_pin_data")
        val title = pin.text("title") ?: story?.optJSONObject("metadata")?.text("pin_title")
        val description = pin.text("description")?.let { Parser.unescapeEntities(it, false) } // llega con &#8211; y similares
        val pinner = pin.optJSONObject("pinner")
        ExtractedPost(
            network = Network.PINTEREST,
            title = title,
            text = listOfNotNull(description, pin.text("link")).joinToString("\n\n").ifBlank { null },
            authorName = pinner?.text("full_name"),
            authorHandle = pinner?.text("profile_url")?.toHttpUrlOrNull()?.pathSegments?.firstOrNull { it.isNotBlank() }?.let { "@$it" },
            publishedAt = null, // ponytail: la API de widgets no da la fecha del pin
            media = story?.let(::pagesMedia)?.ifEmpty { null } ?: listOfNotNull(video(pin.optJSONObject("videos")) ?: image(pin)),
            resolvedUrl = resolved,
        )
    }

    private fun pagesMedia(story: JSONObject): List<ExtractedMedia> {
        val pages = story.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).mapNotNull { i ->
            val page = pages.optJSONObject(i) ?: return@mapNotNull null
            video(page.optJSONObject("video")) ?: page.optJSONObject("image")?.optJSONObject("images")?.optJSONObject("originals")?.let { sized(MediaType.IMAGE, it) }
        }
    }

    /** El mp4 más ancho de `video_list` (las variantes HLS .m3u8 no se pueden guardar como un archivo). */
    private fun video(videos: JSONObject?): ExtractedMedia? {
        val list = videos?.optJSONObject("video_list") ?: return null
        return list.keys().asSequence().mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("url").substringBefore('?').endsWith(".mp4") }
            .maxByOrNull { it.optInt("width") }?.let { sized(MediaType.VIDEO, it) }
    }

    private fun image(pin: JSONObject): ExtractedMedia? {
        val images = pin.optJSONObject("images") ?: return null
        val best = images.keys().asSequence().mapNotNull { images.optJSONObject(it) }.maxByOrNull { it.optInt("width") } ?: return null
        val url = best.optString("url").ifBlank { return null }
        val bigger = Regex("""/\d+x/""").find(url)?.let { size ->
            listOf("/originals/", "/736x/").map { url.replaceRange(size.range, it) }.firstOrNull(::exists)
        }
        // El tamaño real de originals/736x no se conoce sin descargarla; se deja el de la variante de la API (misma proporción).
        return ExtractedMedia(MediaType.IMAGE, bigger ?: url, best.optInt("width").takeIf { it > 0 }, best.optInt("height").takeIf { it > 0 })
    }

    private fun sized(type: MediaType, o: JSONObject) = o.optString("url").ifBlank { null }?.let {
        ExtractedMedia(type, it, o.optInt("width").takeIf { w -> w > 0 }, o.optInt("height").takeIf { h -> h > 0 })
    }

    private fun exists(url: String): Boolean = runCatching {
        client.newCall(request(url).head().build()).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    /** pin.it redirige (a veces pasando por api.pinterest.com/url_shortener) hasta pinterest.com/pin/<id>. */
    private fun resolveShortLink(url: String): String =
        client.newCall(request(url).build()).execute().use { response ->
            UrlNormalizer.canonicalize(response.request.url.toString())?.takeIf { pinId(it) != null }
                ?: throw ExtractionException("Short link is not a pin")
        }

    private fun getJson(url: String): JSONObject = client.newCall(request(url).build()).execute().use { response ->
        if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
        try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
    }

    /** Un User-Agent que dice quién es, como con Threads e Instagram: nada de hacerse pasar por un navegador. */
    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", ThreadsExtractor.USER_AGENT)

    private fun pinId(url: String): String? {
        val canonical = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        val s = canonical.pathSegments
        return if (canonical.host == "pinterest.com" && s.size == 2 && s[0] == "pin" && s[1].all(Char::isDigit) && s[1].isNotEmpty()) s[1] else null
    }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().ifBlank { null }
}
