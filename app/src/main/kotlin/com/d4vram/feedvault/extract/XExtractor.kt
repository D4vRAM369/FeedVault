package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import java.time.Instant
import kotlin.math.PI
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

/**
 * Tuits de X por su canal oficial de embeds (`cdn.syndication.twimg.com`), el mismo que usan las webs
 * que incrustan tuits. Sin cuenta: texto, autor, fecha, fotos y vídeo. Los tuits largos llegan
 * recortados (solo traen el id de `note_tweet`): se guardan como copia incompleta.
 */
class XExtractor(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://cdn.syndication.twimg.com",
) : Extractor {
    override val network = Network.X

    override fun canHandle(url: String) = statusId(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val id = statusId(url) ?: throw ExtractionException("Not a post URL")
        val request = Request.Builder().url("$baseUrl/tweet-result?id=$id&token=${syndicationToken(id)}&lang=es").build()
        val json = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
        }
        // Borrado, protegido o respuesta vacía: que responda el genérico.
        if (json.optString("__typename") != "Tweet" || !json.has("text")) throw ExtractionException("Post unavailable")
        val user = json.optJSONObject("user")
        val article = article(json)
        val text = text(json) + article?.first.orEmpty()
        val media = media(json) + listOfNotNull(article?.second)
        ExtractedPost(
            network = Network.X,
            title = null,
            text = text.ifBlank { null },
            authorName = user?.optString("name")?.ifBlank { null },
            authorHandle = user?.optString("screen_name")?.ifBlank { null }?.let { "@$it" },
            publishedAt = json.optString("created_at").ifBlank { null }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            media = media,
            // Tuit largo (note_tweet), artículo de X (solo trae el enlace) o algún medio sin mp4: copia incompleta.
            complete = !json.has("note_tweet") && ARTICLE !in text && article == null && media.size == mediaCount(json),
        )
    }

    /** Recorta por `display_text_range` (code points: fuera menciones iniciales y el t.co de los medios) y expande los t.co. */
    private fun text(json: JSONObject): String {
        var text = json.getString("text")
        json.optJSONArray("display_text_range")?.let { range ->
            val cps = text.codePoints().toArray()
            val start = range.optInt(0).coerceIn(0, cps.size)
            val end = range.optInt(1, cps.size).coerceIn(start, cps.size)
            text = String(cps, start, end - start)
        }
        json.optJSONObject("entities")?.optJSONArray("urls")?.let { urls ->
            for (i in 0 until urls.length()) {
                val u = urls.getJSONObject(i)
                val short = u.optString("url").takeIf { it.startsWith("https://t.co/") } ?: continue
                val expanded = u.optString("expanded_url").takeIf { it.startsWith("http") } ?: continue // JSON null = "null"
                text = text.replace(short, expanded)
            }
        }
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
    }

    /**
     * Artículo de X: el CDN solo da título, resumen recortado y portada; el cuerpo lo trae la captura (XPageParser.article).
     * Con esto, si la captura falla, el post no se queda solo con el enlace.
     */
    private fun article(json: JSONObject): Pair<String, ExtractedMedia?>? {
        val article = json.optJSONObject("article") ?: return null
        val title = article.optString("title").ifBlank { return null }
        val summary = article.optString("preview_text").trim().ifBlank { null }
        val cover = article.optJSONObject("cover_media")?.optJSONObject("media_info")?.optString("original_img_url")
            ?.takeIf { it.startsWith("https://") }?.let { ExtractedMedia(MediaType.IMAGE, it) }
        return "\n\n## $title" + (summary?.let { "\n\n$it" } ?: "") to cover
    }

    private fun mediaCount(json: JSONObject) = json.optJSONArray("mediaDetails")?.length() ?: 0

    private fun media(json: JSONObject): List<ExtractedMedia> {
        val details = json.optJSONArray("mediaDetails") ?: return emptyList()
        return (0 until details.length()).mapNotNull { i ->
            val m = details.getJSONObject(i)
            val info = m.optJSONObject("original_info")
            val w = info?.optInt("width")?.takeIf { it > 0 }
            val h = info?.optInt("height")?.takeIf { it > 0 }
            when (m.optString("type")) {
                "photo" -> m.optString("media_url_https").ifBlank { null }?.let { ExtractedMedia(MediaType.IMAGE, "$it?name=orig", w, h) }
                "video" -> bestMp4(m)?.let { ExtractedMedia(MediaType.VIDEO, it, w, h) }
                "animated_gif" -> bestMp4(m)?.let { ExtractedMedia(MediaType.GIF, it, w, h) }
                else -> null
            }
        }
    }

    /** La variante mp4 de mayor bitrate. Solo HLS (.m3u8) = nada: no sabemos guardarlo aún. */
    private fun bestMp4(media: JSONObject): String? {
        val variants = media.optJSONObject("video_info")?.optJSONArray("variants") ?: return null
        return (0 until variants.length()).map { variants.getJSONObject(it) }
            .filter { it.optString("content_type") == "video/mp4" && it.optString("url").isNotBlank() }
            .maxByOrNull { it.optLong("bitrate") }?.optString("url")
    }

    private fun statusId(url: String): String? {
        val canonical = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        if (canonical.host != "x.com") return null
        return STATUS_ID.find(canonical.encodedPath)?.groupValues?.get(1)
    }

    private companion object {
        val STATUS_ID = Regex("""/status/(\d+)""")
        val ARTICLE = Regex("""x\.com/i/article/""")
    }
}

/**
 * El token que pide el CDN de embeds: `((id / 1e15) * π).toString(36)` sin ceros ni punto, como `react-tweet`.
 * La fracción sigue a V8 (`DoubleToRadixCString`): los dígitos justos para identificar el double, con redondeo.
 */
internal fun syndicationToken(id: String): String {
    val value = id.toDouble() / 1e15 * PI
    var integer = floor(value)
    var fraction = value - integer
    var delta = maxOf(0.5 * (Math.nextUp(value) - value), Double.MIN_VALUE)
    val digits = mutableListOf<Int>()
    if (fraction >= delta) {
        do {
            fraction *= 36
            delta *= 36
            val digit = fraction.toInt()
            digits += digit
            fraction -= digit
            if ((fraction > 0.5 || (fraction == 0.5 && digit % 2 == 1)) && fraction + delta > 1) {
                // Redondeo hacia arriba, con acarreo hacia la izquierda.
                while (true) {
                    if (digits.isEmpty()) { integer += 1; break }
                    val last = digits.removeAt(digits.lastIndex)
                    if (last + 1 < 36) { digits += last + 1; break }
                }
                break
            }
        } while (fraction >= delta)
    }
    val fractionText = digits.joinToString("") { it.toString(36) }
    return (integer.toLong().toString(36) + "." + fractionText).replace(Regex("(0+|\\.)"), "")
}
