package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/**
 * Tuits de X por la API de la propia web de X como invitado (sin cuenta): primero un token de invitado, luego la
 * consulta GraphQL `TweetResultByRestId`. Texto (también el entero de los tuits largos), autor, fecha, fotos y vídeo.
 * Antes iba por el canal de embeds (`cdn.syndication.twimg.com`), que desde el 18-12-2026 responde 403 a todo.
 * La respuesta se pasa a la forma del canal de embeds ([toEmbedShape]) para que el resto no cambie.
 */
class XExtractor(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://api.x.com",
) : Extractor {
    override val network = Network.X

    override fun canHandle(url: String) = statusId(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val id = statusId(url) ?: throw ExtractionException("Not a post URL")
        // ponytail: un token de invitado por extracción (2 peticiones); guardarlo unas horas si X limita activate.json.
        val guest = call(Request.Builder().url("$baseUrl/1.1/guest/activate.json").post(ByteArray(0).toRequestBody()))
            .optString("guest_token").ifBlank { throw ExtractionException("No guest token") }
        val query = "$baseUrl/graphql/$QUERY_ID/TweetResultByRestId".toHttpUrl().newBuilder()
            .addQueryParameter("variables", """{"tweetId":"$id","withCommunity":false,"includePromotedContent":false,"withVoice":false}""")
            .addQueryParameter("features", FEATURES)
            .build()
        val result = call(Request.Builder().url(query).header("x-guest-token", guest))
            .optJSONObject("data")?.optJSONObject("tweetResult")?.optJSONObject("result")
        val json = toEmbedShape(result)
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
            // Artículo de X (el cuerpo lo trae la captura) o algún medio sin mp4: copia incompleta.
            complete = ARTICLE !in text && article == null && media.size == mediaCount(json),
        )
    }

    /** Petición a X con el token público de su web; cualquier fallo (403, 429, no JSON) = el genérico toma el relevo. */
    private fun call(request: Request.Builder): JSONObject =
        client.newCall(request.header("Authorization", "Bearer $WEB_BEARER").build()).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
        }

    /**
     * Respuesta de GraphQL → la forma del canal de embeds que leen [text], [media] y [article]. El tuit largo
     * (`note_tweet`) trae el texto entero con sus enlaces, sin `display_text_range`. Sin tuit = objeto vacío.
     */
    private fun toEmbedShape(result: JSONObject?): JSONObject {
        val tweet = if (result?.optString("__typename") == "TweetWithVisibilityResults") result.optJSONObject("tweet") else result
        if (tweet?.optString("__typename") != "Tweet") return JSONObject()
        val legacy = tweet.optJSONObject("legacy") ?: return JSONObject()
        val user = tweet.optJSONObject("core")?.optJSONObject("user_results")?.optJSONObject("result")
        // X movió nombre y usuario de `legacy` a `core`; se leen los dos.
        val profiles = listOfNotNull(user?.optJSONObject("core"), user?.optJSONObject("legacy"))
        fun profile(key: String) = profiles.firstNotNullOfOrNull { it.optString(key).ifBlank { null } }.orEmpty()
        val note = tweet.optJSONObject("note_tweet")?.optJSONObject("note_tweet_results")?.optJSONObject("result")
        return JSONObject().apply {
            put("__typename", "Tweet")
            if (note != null && note.has("text")) {
                put("text", note.getString("text"))
                note.optJSONObject("entity_set")?.let { put("entities", it) }
            } else {
                put("text", legacy.optString("full_text"))
                legacy.optJSONArray("display_text_range")?.let { put("display_text_range", it) }
                legacy.optJSONObject("entities")?.let { put("entities", it) }
            }
            legacy.optJSONObject("extended_entities")?.optJSONArray("media")?.let { put("mediaDetails", it) }
            put("user", JSONObject().put("name", profile("name")).put("screen_name", profile("screen_name")))
            runCatching { put("created_at", ZonedDateTime.parse(legacy.optString("created_at"), CREATED_AT).toInstant().toString()) }
            tweet.optJSONObject("article")?.optJSONObject("article_results")?.optJSONObject("result")?.let { put("article", it) }
        }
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

        // Token público que la web de X lleva en su JavaScript (lo usan yt-dlp y gallery-dl); no es una cuenta.
        const val WEB_BEARER = "AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
        // Id de la consulta: si X lo retira, responde 4xx y salta el genérico. Buscar el nuevo en el JS de x.com.
        const val QUERY_ID = "Xl5pC_lBk_gcO2ItU39DQw"
        const val FEATURES = """{"longform_notetweets_consumption_enabled":true,"articles_preview_enabled":true,"responsive_web_twitter_article_tweet_consumption_enabled":true}"""
        // «Thu Dec 17 07:20:35 +0000 2026»
        val CREATED_AT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH)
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
