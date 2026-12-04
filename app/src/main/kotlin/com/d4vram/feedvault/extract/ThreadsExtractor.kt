package com.d4vram.feedvault.extract

import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.UrlNormalizer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/**
 * Texto, autor y fecha de un post de Threads desde su página `/embed`, la que usan las webs que lo incrustan.
 * Va con un User-Agent que dice quién es: a un «navegador» sin sesión Threads le sirve un muro de login
 * vacío, y a un cliente que se identifica le da el HTML ya pintado.
 * El embed no trae imágenes, vídeo ni el resto del hilo: la copia queda incompleta y se completa con la
 * captura visible (como Reddit, D-015).
 */
class ThreadsExtractor(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://www.threads.com",
) : Extractor {
    override val network = Network.THREADS

    override fun canHandle(url: String) = postRef(url) != null

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        val (user, code) = postRef(url) ?: throw ExtractionException("Not a post URL")
        val request = Request.Builder().url("$baseUrl/@$user/post/$code/embed").header("User-Agent", USER_AGENT).build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            response.body.cappedString()
        }
        parseThreadsEmbed(html) ?: throw ExtractionException("Post unavailable")
    }

    private fun postRef(url: String): Pair<String, String>? {
        val canonical = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return null
        if (canonical.host != "threads.com") return null
        val s = canonical.pathSegments
        if (s.size < 3 || !s[0].startsWith("@") || s[1] != "post" || s[2].isBlank()) return null
        return s[0].removePrefix("@") to s[2]
    }

    companion object {
        /** Se identifica como app, no como navegador (ver arriba). */
        const val USER_AGENT = "FeedVault (Android; personal archive)"
    }
}

/**
 * El post es el último bloque con botón «Follow»; si responde a otro, ese otro va antes (`BodyContainerParent`)
 * y se ignora. null si no hay post (borrado, privado o muro de login).
 */
internal fun parseThreadsEmbed(html: String): ExtractedPost? {
    val doc = Jsoup.parse(html)
    val main = doc.select("div.OuterContainerFollowButton").lastOrNull() ?: return null
    val body = main.selectFirst(".BodyContainerNoThreadLine .BodyTextContainer") ?: return null
    val handle = main.selectFirst(".HeaderContainerFull .HeaderLink span")?.text()?.ifBlank { null }
    val timestamp = main.selectFirst(".BodyContainerNoThreadLine .PostDateContainer .Timestamp")?.text()
    return ExtractedPost(
        network = Network.THREADS,
        title = null,
        text = threadsText(body).ifBlank { null },
        authorName = null, // el embed solo da el nombre de usuario
        authorHandle = handle?.let { "@$it" },
        publishedAt = timestamp?.let(::parseThreadsTimestamp),
        media = emptyList(),
        complete = false, // sin medios ni hilo: los trae la captura visible
    )
}

/** Los enlaces van envueltos en `l.facebook.com/l.php?u=…` (o `l.threads.com`) y con el texto recortado: la URL real. */
private fun threadsText(body: Element): String {
    val copy = body.clone()
    copy.select("br").forEach { it.replaceWith(TextNode("\n")) }
    copy.select("a[href]").forEach { a ->
        val href = a.attr("href")
        val real = href.toHttpUrlOrNull()?.takeIf { it.host in LINK_WRAPPERS }?.queryParameter("u") ?: return@forEach
        a.text(real)
    }
    return copy.wholeText().trim()
}

private val LINK_WRAPPERS = setOf("l.facebook.com", "l.threads.com", "l.instagram.com")
private val TIMESTAMP = DateTimeFormatter.ofPattern("h:mm a · MMM d, yyyy", Locale.US)

/**
 * «10:04 AM · Jan 31, 2024». ponytail: la zona no viene en la página; se supone la hora del Pacífico
 * (sede de Meta). Si se ve desfase en el móvil, pasar a la fecha sola.
 */
internal fun parseThreadsTimestamp(text: String): Long? = runCatching {
    LocalDateTime.parse(text.trim(), TIMESTAMP).atZone(ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli()
}.getOrNull()
