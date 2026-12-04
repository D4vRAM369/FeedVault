package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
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
            try { JSONObject(response.body.string()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
        }
        // Borrado, protegido o respuesta vacía: que responda el genérico.
        if (json.optString("__typename") != "Tweet" || !json.has("text")) throw ExtractionException("Post unavailable")
        val user = json.optJSONObject("user")
        ExtractedPost(
            network = Network.X,
            title = null,
            text = text(json),
            authorName = user?.optString("name")?.ifBlank { null },
            authorHandle = user?.optString("screen_name")?.ifBlank { null }?.let { "@$it" },
            publishedAt = json.optString("created_at").ifBlank { null }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            media = media(json),
            complete = !json.has("note_tweet"),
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
                val expanded = u.optString("expanded_url").ifBlank { null } ?: continue
                text = text.replace(u.optString("url"), expanded)
            }
        }
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
    }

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
    }
}

/**
 * El token que pide el CDN de embeds: `(id / 1e15 * π)` en base 36, sin ceros ni punto.
 * Mismo algoritmo que la librería `react-tweet` (lo que hace el JS de las webs que incrustan tuits).
 */
internal fun syndicationToken(id: String): String {
    val x = id.toDouble() / 1e15 * PI
    val out = StringBuilder(x.toLong().toString(36))
    var fraction = x - floor(x)
    if (fraction > 0) {
        out.append('.')
        repeat(11) {
            if (fraction == 0.0) return@repeat
            fraction *= 36
            val digit = fraction.toInt()
            out.append(digit.toString(36))
            fraction -= digit
        }
    }
    return out.toString().replace(Regex("(0+|\\.)"), "")
}
