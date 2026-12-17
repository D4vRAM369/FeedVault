package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Posts de Bluesky por la API pública del AppView (`public.api.bsky.app`), sin cuenta.
 * Trae el post y el hilo del autor (sus respuestas encadenadas) con `getPostThreadV2`; si esa
 * llamada (aún «unspecced») falla, cae a `getPostThread` estable con solo el post.
 * El vídeo se pide como blob mp4 al servidor del autor (PDS): el AppView solo lo da en HLS.
 */
class BlueskyExtractor(
    private val client: OkHttpClient,
    private val apiBase: String = "https://public.api.bsky.app",
    private val plcBase: String = "https://plc.directory",
) : Extractor {
    override val network = Network.BLUESKY

    override fun canHandle(url: String) = postRef(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val (actor, rkey) = postRef(url) ?: throw ExtractionException("Not a post URL")
        val atUri = "at://$actor/app.bsky.feed.post/$rkey"
        val posts = try {
            authorThread(atUri)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            listOf(singlePost(atUri)) // ponytail: V2 es «unspecced»; si cambia, al menos el post
        }
        val root = posts.first()
        val author = root.getJSONObject("author")
        var complete = true
        val pds by lazy { runCatching { pdsOf(author.getString("did")) }.getOrNull() }
        val media = posts.flatMap { post ->
            embedMedia(post.optJSONObject("embed"), post.getJSONObject("author").getString("did")) { did, cid ->
                // Vídeo de otro autor (cita) o PDS desconocido: sin vídeo, copia incompleta.
                pds?.takeIf { did == author.getString("did") }?.let { blobUrl(it, did, cid) }.also { if (it == null) complete = false }
            }
        }
        ExtractedPost(
            network = Network.BLUESKY,
            title = null,
            text = posts.joinToString("\n\n") { text(it) }.trim().ifBlank { null },
            authorName = author.optString("displayName").ifBlank { null },
            authorHandle = "@" + author.getString("handle"),
            publishedAt = root.getJSONObject("record").optString("createdAt").ifBlank { null }
                ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            media = media,
            complete = complete,
        )
    }

    /** El post y, en orden, las respuestas del propio autor que lo continúan (`opThread`). */
    private fun authorThread(atUri: String): List<JSONObject> {
        val url = "$apiBase/xrpc/app.bsky.unspecced.getPostThreadV2".toHttpUrl().newBuilder()
            .addQueryParameter("anchor", atUri).addQueryParameter("above", "false").addQueryParameter("below", "20")
            .addQueryParameter("branchingFactor", "1").addQueryParameter("sort", "oldest").build()
        val items = getJson(url.toString()).getJSONArray("thread")
        val posts = (0 until items.length()).map { items.getJSONObject(it) }
            .filter { it.optInt("depth", -1) >= 0 }
            .mapNotNull { it.getJSONObject("value").takeIf { v -> v.optBoolean("opThread") }?.optJSONObject("post") }
        if (posts.isEmpty()) throw ExtractionException("Empty thread")
        return posts
    }

    private fun singlePost(atUri: String): JSONObject {
        val url = "$apiBase/xrpc/app.bsky.feed.getPostThread".toHttpUrl().newBuilder()
            .addQueryParameter("uri", atUri).addQueryParameter("depth", "0").addQueryParameter("parentHeight", "0").build()
        // Borrado o bloqueado: `thread` es notFoundPost/blockedPost, sin `post`.
        return getJson(url.toString()).getJSONObject("thread").optJSONObject("post") ?: throw ExtractionException("Post unavailable")
    }

    /** Texto con los enlaces completos (Bluesky los muestra recortados: «bsky.app/settings/bet...»), la tarjeta de enlace y la cita, si las hay. */
    private fun text(post: JSONObject): String {
        val record = post.getJSONObject("record")
        val embed = post.optJSONObject("embed")
        return expandLinks(record.optString("text"), record.optJSONArray("facets")) + linkCard(embed) + quoted(embed)
    }

    /** Tarjeta de enlace: Bluesky suele quitar la URL del texto cuando la pone, así que sin esto el enlace se pierde. */
    private fun linkCard(embed: JSONObject?): String {
        val card = external(embed) ?: return ""
        val uri = card.optString("uri").ifBlank { return "" }
        val title = card.optString("title").ifBlank { uri }
        val description = card.optString("description").ifBlank { null }
        return "\n\n[$title]($uri)" + (description?.let { "\n$it" } ?: "")
    }

    /** La tarjeta va sola (`external#view`) o junto a una cita (`recordWithMedia#view`, en `media`). */
    private fun external(embed: JSONObject?): JSONObject? = when (embed?.optString("\$type")) {
        "app.bsky.embed.external#view" -> embed.optJSONObject("external")
        "app.bsky.embed.recordWithMedia#view" -> external(embed.optJSONObject("media"))
        else -> null
    }

    private fun quoted(embed: JSONObject?): String {
        val record = when (embed?.optString("\$type")) {
            "app.bsky.embed.record#view" -> embed.optJSONObject("record")
            "app.bsky.embed.recordWithMedia#view" -> embed.optJSONObject("record")?.optJSONObject("record")
            else -> null
        } ?: return ""
        val text = record.optJSONObject("value")?.optString("text")?.ifBlank { null } ?: return ""
        val handle = record.optJSONObject("author")?.optString("handle")?.ifBlank { null }
        return "\n\n> " + text.replace("\n", "\n> ") + (handle?.let { "\n> — @$it" } ?: "")
    }

    private fun embedMedia(embed: JSONObject?, did: String, video: (String, String) -> String?): List<ExtractedMedia> =
        when (embed?.optString("\$type")) {
            "app.bsky.embed.images#view" -> embed.optJSONArray("images").objects().mapNotNull { img ->
                val ratio = img.optJSONObject("aspectRatio")
                img.optString("fullsize").ifBlank { null }?.let {
                    ExtractedMedia(MediaType.IMAGE, it, ratio?.optInt("width")?.takeIf { w -> w > 0 }, ratio?.optInt("height")?.takeIf { h -> h > 0 })
                }
            }
            "app.bsky.embed.video#view" -> {
                val ratio = embed.optJSONObject("aspectRatio")
                listOfNotNull(embed.optString("cid").ifBlank { null }?.let { cid -> video(did, cid) }?.let {
                    ExtractedMedia(MediaType.VIDEO, it, ratio?.optInt("width")?.takeIf { w -> w > 0 }, ratio?.optInt("height")?.takeIf { h -> h > 0 })
                })
            }
            // Miniatura de la tarjeta de enlace: del CDN de Bluesky, como las fotos.
            "app.bsky.embed.external#view" -> listOfNotNull(
                embed.optJSONObject("external")?.optString("thumb")?.ifBlank { null }?.let { ExtractedMedia(MediaType.IMAGE, it) },
            )
            "app.bsky.embed.recordWithMedia#view" -> embedMedia(embed.optJSONObject("media"), did, video)
            else -> emptyList()
        }

    /** Servidor (PDS) donde vive la cuenta: lo dice su documento DID (did:plc en plc.directory, did:web en su dominio). */
    private fun pdsOf(did: String): String {
        val docUrl = when {
            did.startsWith("did:plc:") -> "$plcBase/$did"
            did.startsWith("did:web:") -> "https://${did.removePrefix("did:web:")}/.well-known/did.json"
            else -> throw ExtractionException("Unknown DID method")
        }
        val services = getJson(docUrl).getJSONArray("service").objects()
        return services.first { it.optString("id").endsWith("#atproto_pds") }.getString("serviceEndpoint").trimEnd('/')
    }

    private fun blobUrl(pds: String, did: String, cid: String) = "$pds/xrpc/com.atproto.sync.getBlob".toHttpUrl().newBuilder()
        .addQueryParameter("did", did).addQueryParameter("cid", cid).build().toString()

    private fun getJson(url: String): JSONObject = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
        try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
    }

    private fun postRef(url: String): Pair<String, String>? {
        val canonical = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        if (canonical.host != "bsky.app") return null
        val s = canonical.pathSegments
        return if (s.size >= 4 && s[0] == "profile" && s[2] == "post" && s[1].isNotBlank() && s[3].isNotBlank()) s[1] to s[3] else null
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}

/** Sustituye cada enlace (facet) por su URI completa. Los índices son bytes UTF-8, no caracteres. */
internal fun expandLinks(text: String, facets: JSONArray?): String {
    if (facets == null || facets.length() == 0) return text
    val links = (0 until facets.length()).map { facets.getJSONObject(it) }.mapNotNull { facet ->
        val uri = facet.optJSONArray("features")?.let { f ->
            (0 until f.length()).map { f.getJSONObject(it) }.firstOrNull { it.optString("\$type") == "app.bsky.richtext.facet#link" }?.optString("uri")
        }?.ifBlank { null } ?: return@mapNotNull null
        val index = facet.optJSONObject("index") ?: return@mapNotNull null
        Triple(index.optInt("byteStart", -1), index.optInt("byteEnd", -1), uri)
    }
    var bytes = text.toByteArray(Charsets.UTF_8)
    // De atrás hacia delante: así los índices de los enlaces anteriores siguen valiendo.
    for ((start, end, uri) in links.sortedByDescending { it.first }) {
        if (start < 0 || end > bytes.size || start >= end) continue
        bytes = bytes.copyOfRange(0, start) + uri.toByteArray(Charsets.UTF_8) + bytes.copyOfRange(end, bytes.size)
    }
    return String(bytes, Charsets.UTF_8)
}
