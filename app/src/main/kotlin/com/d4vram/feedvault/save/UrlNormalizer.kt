package com.d4vram.feedvault.save

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Saca la URL de un texto compartido y la deja en forma canónica, para que el mismo post
 * compartido desde dos apps (twitter.com / x.com, con o sin ?igsh=…) se detecte como duplicado.
 */
object UrlNormalizer {
    private val URL_IN_TEXT = Regex("""https?://\S+""")
    private const val TRAILING_PUNCTUATION = ".,;:)]»\""
    private val LINK_WRAPPERS = setOf("l.threads.com", "l.instagram.com")
    private val HOST_PREFIXES = listOf("www.", "m.", "mobile.")
    private val HOST_ALIASES = mapOf("twitter.com" to "x.com", "threads.net" to "threads.com")
    private val TRACKING_PARAMS = setOf("igsh", "igshid", "si", "s", "share_id", "ref", "ref_src", "fbclid", "gclid", "xmt")

    fun firstUrl(sharedText: String): String? =
        URL_IN_TEXT.find(sharedText)?.value?.trimEnd { it in TRAILING_PUNCTUATION }

    fun canonicalize(url: String): String? {
        val parsed = url.trim().toHttpUrlOrNull() ?: return null // también rechaza ftp:// y basura
        if (parsed.host in LINK_WRAPPERS) {
            return parsed.queryParameter("u")?.let(::canonicalize)
        }

        var host = parsed.host
        HOST_PREFIXES.firstOrNull { host.startsWith(it) }?.let { host = host.removePrefix(it) }
        host = HOST_ALIASES[host] ?: host

        val builder = parsed.newBuilder().scheme("https").fragment(null)
        var path = parsed.encodedPath
        val params = parsed.params().toMutableList()

        if (host == "youtu.be") {
            host = "youtube.com"
            params += "v" to path.trim('/')
            path = "/watch"
        }

        val kept = params
            .filterNot { (name, _) -> name.startsWith("utm_") || name in TRACKING_PARAMS || (name == "t" && host == "x.com") }
            .sortedWith(compareBy({ it.first }, { it.second }))
        builder.host(host).query(null)
        kept.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        builder.encodedPath(path.trimEnd('/').ifEmpty { "/" })
        return builder.build().toString()
    }

    private fun HttpUrl.params(): List<Pair<String, String?>> =
        (0 until querySize).map { queryParameterName(it) to queryParameterValue(it) }
}
