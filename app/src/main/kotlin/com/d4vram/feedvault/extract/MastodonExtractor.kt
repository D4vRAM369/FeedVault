package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import com.d4vram.feedvault.save.UrlNormalizer
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.TextNode

/**
 * Posts de Mastodon por la API pública de la instancia que aparece en el enlace (`/api/v1/statuses/:id`),
 * sin cuenta. Mastodon no tiene un dominio fijo: se reconoce por la forma de la ruta (`/@usuario/123`).
 * Un post de otra instancia visto desde la tuya funciona igual: tu instancia ya tiene su copia.
 * Si la instancia exige sesión (algunas cierran la API), responde el genérico.
 */
class MastodonExtractor(
    private val client: OkHttpClient,
    /** Para los tests: a qué servidor se pregunta por cada host. */
    private val apiBase: (host: String) -> String = { "https://$it" },
) : Extractor {
    override val network = Network.MASTODON

    override fun canHandle(url: String) = statusRef(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val (host, id) = statusRef(url) ?: throw ExtractionException("Not a post URL")
        val base = apiBase(host)
        var status = getJson("$base/api/v1/statuses/$id")
        status.optJSONObject("reblog")?.let { status = it } // un impulso (boost): lo que importa es el original
        val posts = listOf(status) + authorReplies(base, status)
        val account = status.getJSONObject("account")
        val media = posts.flatMap { media(it.optJSONArray("media_attachments")) }
        val attachments = posts.sumOf { it.optJSONArray("media_attachments")?.length() ?: 0 }
        ExtractedPost(
            network = Network.MASTODON,
            title = null,
            text = posts.joinToString("\n\n") { text(it) }.trim().ifBlank { null },
            // Sin nombre visible, las apps de Mastodon enseñan el usuario: igual aquí.
            authorName = account.optString("display_name").ifBlank { account.optString("username") }.ifBlank { null },
            authorHandle = handle(account, host),
            publishedAt = status.optString("created_at").ifBlank { null }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            media = media,
            // Audio y adjuntos desconocidos no se guardan: falta algo.
            complete = media.size == attachments,
        )
    }

    /**
     * El hilo del autor: sus respuestas encadenadas a su propio post, en orden.
     * Si el contexto no se puede leer, el post se guarda solo (no es motivo para fallar).
     */
    private fun authorReplies(base: String, status: JSONObject): List<JSONObject> {
        val descendants = runCatching { getJson("$base/api/v1/statuses/${status.getString("id")}/context").getJSONArray("descendants") }
            .getOrNull().objects()
        val authorId = status.getJSONObject("account").getString("id")
        val chain = mutableListOf<JSONObject>()
        var current = status.getString("id")
        while (true) {
            val next = descendants.firstOrNull { it.optString("in_reply_to_id") == current && it.optJSONObject("account")?.optString("id") == authorId }
                ?: break
            chain += next
            current = next.getString("id")
        }
        return chain
    }

    private fun text(status: JSONObject): String {
        val warning = status.optString("spoiler_text").ifBlank { null }?.let { "CW: $it\n\n" } ?: ""
        val quote = status.optJSONObject("quote")?.optJSONObject("quoted_status")?.let { q ->
            val body = htmlToText(q.optString("content")).ifBlank { null } ?: return@let ""
            val who = q.optJSONObject("account")?.optString("acct")?.ifBlank { null }
            "\n\n> " + body.replace("\n", "\n> ") + (who?.let { "\n> — @$it" } ?: "")
        } ?: ""
        return warning + htmlToText(status.optString("content")) + quote
    }

    private fun media(attachments: JSONArray?): List<ExtractedMedia> = attachments.objects().mapNotNull { m ->
        val type = when (m.optString("type")) {
            "image" -> MediaType.IMAGE
            "video" -> MediaType.VIDEO
            "gifv" -> MediaType.GIF // mp4 sin sonido en bucle
            else -> return@mapNotNull null
        }
        // `url` puede ser null si la instancia aún no copió el archivo de otra: entonces vale el original remoto.
        val src = m.optString("url").takeIf { it.startsWith("http") } ?: m.optString("remote_url").takeIf { it.startsWith("http") }
            ?: return@mapNotNull null
        val original = m.optJSONObject("meta")?.optJSONObject("original")
        ExtractedMedia(type, src, original?.optInt("width")?.takeIf { it > 0 }, original?.optInt("height")?.takeIf { it > 0 })
    }

    /** `acct` es «usuario» en su propia instancia y «usuario@dominio» si es de otra: siempre con dominio. */
    private fun handle(account: JSONObject, host: String): String {
        val acct = account.getString("acct")
        return "@" + if ('@' in acct) acct else "$acct@$host"
    }

    private fun getJson(url: String): JSONObject = client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { response ->
        if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
        try { JSONObject(response.body.cappedString()) } catch (e: JSONException) { throw ExtractionException("Not JSON") }
    }

    private fun statusRef(url: String): Pair<String, String>? {
        val canonical = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        if (Network.fromCanonicalUrl(canonical.toString()) != Network.WEB) return null // YouTube también usa /@canal/…
        val id = STATUS_PATHS.firstNotNullOfOrNull { it.matchEntire(canonical.encodedPath)?.groupValues?.get(1) } ?: return null
        return canonical.host to id
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private companion object {
        // ponytail: solo Mastodon; Pleroma/Akkoma (/notice/…) y GoToSocial (/statuses/<ULID>) caen al genérico.
        val STATUS_PATHS = listOf(Regex("""/@[^/]+/(\d+)"""), Regex("""/users/[^/]+/statuses/(\d+)"""))
    }
}

/**
 * HTML de un post de Mastodon → texto: un párrafo por `<p>`, `<br>` como salto de línea y los enlaces
 * con su URL entera (Mastodon esconde parte en `<span class="invisible">`). Menciones y etiquetas se dejan
 * como se ven (@usuario, #tema). La línea «RE: enlace» de una cita sobra: la cita va aparte.
 */
internal fun htmlToText(html: String): String {
    if (html.isBlank()) return ""
    val body = Jsoup.parseBodyFragment(html).body()
    body.select("p.quote-inline").remove()
    body.select("br").forEach { it.replaceWith(TextNode("\n")) }
    body.select("a[href]").forEach { a ->
        if (!a.hasClass("mention") && !a.hasClass("hashtag")) a.text(a.attr("href"))
    }
    val paragraphs = body.select("p")
    val text = if (paragraphs.isEmpty()) body.wholeText() else paragraphs.joinToString("\n\n") { it.wholeText().trim() }
    return text.trim()
}
