package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Posts de Reddit: título, texto, autor, fecha, imagen, galería y vídeo. Por orden:
 * 1. API oficial (oauth.reddit.com) si hay client_id ([auth]);
 * 2. el `.json` público;
 * 3. si Reddit lo bloquea (403), el oEmbed oficial: solo título y autor.
 * El vídeo de Reddit va sin audio (el audio es otra pista DASH): se guarda y el post queda incompleto.
 */
class RedditExtractor(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://www.reddit.com",
    private val auth: RedditAuth? = null,
    private val oauthUrl: String = "https://oauth.reddit.com",
) : Extractor {
    override val network = Network.REDDIT

    override fun canHandle(url: String): Boolean {
        val u = reddit(url) ?: return false
        return idFrom(u) != null || isShareLink(u)
    }

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val u = reddit(url) ?: throw ExtractionException("Not a Reddit URL")
        // /r/x/s/<código>: enlace de compartir que redirige al post. Se sigue y se mira adónde lleva.
        val postUrl = if (idFrom(u) != null) u
        else client.newCall(Request.Builder().url(baseUrl + u.encodedPath).build()).execute().use { it.request.url }
        val id = idFrom(postUrl) ?: throw ExtractionException("Share link did not lead to a post")
        val listing = auth?.let { oauthListing(it, id) } ?: client.newCall(Request.Builder().url("$baseUrl/comments/$id/.json?raw_json=1&limit=1&depth=1").build()).execute().use { response ->
            // 403 = Reddit bloquea el .json anónimo («blocked by network security»). No se esquiva:
            // se pide el oEmbed oficial, que da título y autor, y el post queda incompleto.
            if (response.code == 403) return@use null
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            try { JSONArray(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
        } ?: return@withContext oembed(postUrl)
        val data = listing.optJSONObject(0)?.optJSONObject("data")?.optJSONArray("children")
            ?.optJSONObject(0)?.optJSONObject("data") ?: throw ExtractionException("Empty listing")
        var skipped = false
        val video = data.optJSONObject("secure_media")?.optJSONObject("reddit_video")
            ?: data.optJSONObject("media")?.optJSONObject("reddit_video")
        ExtractedPost(
            network = Network.REDDIT,
            title = data.optString("title").ifBlank { null },
            text = data.optString("selftext").ifBlank { null },
            authorName = null,
            authorHandle = data.optString("author").ifBlank { null }?.let { "u/$it" },
            publishedAt = data.optDouble("created_utc").takeIf { !it.isNaN() }?.let { (it * 1000).toLong() },
            media = when {
                video != null -> listOfNotNull(
                    video.optString("fallback_url").ifBlank { null }
                        ?.let { ExtractedMedia(MediaType.VIDEO, it, video.positiveInt("width"), video.positiveInt("height")) },
                )
                data.optJSONObject("gallery_data") != null -> gallery(data).also { skipped = it.size < galleryCount(data) }
                data.optString("post_hint") == "image" -> listOfNotNull(directImage(data))
                else -> emptyList() // texto o enlace externo: la web enlazada no es un medio del post
            },
            // Enlace corto (redd.it, /s/): la URL larga del post, para que el worker detecte duplicados.
            resolvedUrl = if (u.host == "redd.it" || isShareLink(u)) data.optString("permalink").ifBlank { null }?.let { "https://www.reddit.com$it" } else null,
            complete = video == null && !skipped,
        )
    }

    /**
     * El mismo listado por la API oficial. Un 401 renueva el token una vez. Cualquier otro fallo
     * devuelve null y se sigue por la vía anónima: la API nunca deja un post peor que sin ella.
     */
    private fun oauthListing(auth: RedditAuth, id: String): JSONArray? = runCatching {
        repeat(2) { attempt ->
            val request = Request.Builder().url("$oauthUrl/comments/$id?raw_json=1&limit=1&depth=1")
                .header("Authorization", "Bearer ${auth.token()}")
                .header("User-Agent", auth.userAgent)
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 401 && attempt == 0) { auth.invalidate(); return@use }
                if (!response.isSuccessful) return null
                return JSONArray(response.body.cappedString())
            }
        }
        null
    }.getOrNull()

    /** Título y autor del endpoint oEmbed (público y oficial). Sin texto ni medios: copia incompleta. */
    private fun oembed(postUrl: HttpUrl): ExtractedPost {
        val sub = postUrl.pathSegments.takeIf { it.size >= 4 && it[0] == "r" && it[2] == "comments" }
            ?: throw ExtractionException("HTTP 403") // redd.it sin subreddit: oEmbed no lo acepta
        val target = "https://www.reddit.com/r/${sub[1]}/comments/${sub[3]}/"
        val request = Request.Builder().url("$baseUrl/oembed".toHttpUrl().newBuilder().addQueryParameter("url", target).build()).build()
        val json = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("HTTP 403; oEmbed HTTP ${response.code}")
            try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("HTTP 403; oEmbed not JSON") }
        }
        return ExtractedPost(
            network = Network.REDDIT,
            title = json.optString("title").ifBlank { null } ?: throw ExtractionException("HTTP 403; oEmbed empty"),
            text = null,
            authorName = null,
            authorHandle = json.optString("author_name").ifBlank { null }?.let { "u/$it" },
            publishedAt = null,
            media = emptyList(),
            resolvedUrl = target,
            complete = false,
        )
    }

    /** En el orden de `gallery_data`; se salta lo que Reddit no terminó de procesar. */
    private fun gallery(data: JSONObject): List<ExtractedMedia> {
        val items = data.optJSONObject("gallery_data")?.optJSONArray("items") ?: return emptyList()
        val metadata = data.optJSONObject("media_metadata") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val meta = metadata.optJSONObject(items.getJSONObject(i).optString("media_id")) ?: return@mapNotNull null
            if (meta.optString("status") != "valid") return@mapNotNull null
            // ponytail: solo imágenes (s.u); las animadas (s.mp4) se saltan y el post queda incompleto. Añadir si aparecen.
            val s = meta.optJSONObject("s") ?: return@mapNotNull null
            s.optString("u").ifBlank { null }?.let { ExtractedMedia(MediaType.IMAGE, it, s.positiveInt("x"), s.positiveInt("y")) }
        }
    }

    private fun galleryCount(data: JSONObject) = data.optJSONObject("gallery_data")?.optJSONArray("items")?.length() ?: 0

    private fun directImage(data: JSONObject): ExtractedMedia? {
        val url = data.optString("url_overridden_by_dest").ifBlank { null } ?: return null
        val source = data.optJSONObject("preview")?.optJSONArray("images")?.optJSONObject(0)?.optJSONObject("source")
        val type = if (url.substringBefore('?').endsWith(".gif")) MediaType.GIF else MediaType.IMAGE
        return ExtractedMedia(type, url, source?.positiveInt("width"), source?.positiveInt("height"))
    }

    private fun JSONObject.positiveInt(name: String) = optInt(name).takeIf { it > 0 }

    private fun reddit(url: String): HttpUrl? {
        val u = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        return u.takeIf { it.host == "redd.it" || it.host == "reddit.com" || it.host.endsWith(".reddit.com") }
    }

    private fun idFrom(u: HttpUrl): String? =
        if (u.host == "redd.it") u.pathSegments.firstOrNull()?.takeIf { ID.matches(it) }
        else COMMENTS_ID.find(u.encodedPath)?.groupValues?.get(1)

    private fun isShareLink(u: HttpUrl) = u.pathSegments.let { it.size == 4 && it[0] == "r" && it[2] == "s" }

    private companion object {
        val ID = Regex("[a-z0-9]+")
        val COMMENTS_ID = Regex("""/comments/([a-z0-9]+)""")
    }
}
