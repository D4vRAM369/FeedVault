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
    private val PINTEREST_HOST = Regex("""^(?:[a-z]{2}\.)?pinterest\.[a-z.]+$""")
    private val PINTEREST_PIN = Regex("""^/pin/(?:[^/]*--)?(\d+)""")
    private val REDDIT_POST = Regex("""^/r/[^/]+/comments/[a-z0-9]+""")
    private val TRACKING_PARAMS = setOf("igsh", "igshid", "si", "s", "share_id", "ref", "ref_src", "fbclid", "gclid", "xmt", "slof", "hwta", "mibextid", "_rdr")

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

        // Pinterest: el mismo pin llega como es.pinterest.com/pin/<id>/sent/?invite_code=… o con el título en la ruta.
        if (PINTEREST_HOST.matches(host)) {
            host = "pinterest.com"
            PINTEREST_PIN.find(path)?.let { pin -> path = "/pin/${pin.groupValues[1]}"; params.clear() }
        }

        // X: el tuit es el id; ?s=, ?t=, ?a=… cambian en cada compartido.
        if (host == "x.com" && "/status/" in path) params.clear()
        // TikTok: el vídeo (o la foto) es el id; ?_r=, ?_t=, ?is_from_webapp=… son del compartido.
        if (host == "tiktok.com" && ("/video/" in path || "/photo/" in path)) params.clear()

        // Quora: el post es la ruta; ?share=, ?srid= (identifica a quien lo compartió), ?ch=, ?oid=… son del compartido.
        if (host == "quora.com" || host.endsWith(".quora.com")) params.clear()

        // Reddit: el post es /r/<sub>/comments/<id>; el título de la ruta es decorativo y a veces llega
        // doblemente codificado (%25C3%25B1) desde el enlace de compartir, así que rompería los duplicados.
        // old./new./np.reddit.com son el mismo post: sin esto, ni el host ni el slug se normalizaban.
        if (host.endsWith(".reddit.com")) host = "reddit.com"
        if (host == "reddit.com") REDDIT_POST.find(path)?.let { m -> path = m.value; params.clear() }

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

    /**
     * Enlaces que solo redirigen a otro (distinto en cada compartido). Solo para estos se adopta la URL
     * final tras las redirecciones: una URL normal puede redirigir a un login y fusionaría posts distintos.
     * ponytail: lista cerrada; threads.com/share/ no redirige (necesita su extractor, fase 5).
     */
    fun isShortLink(canonicalUrl: String): Boolean {
        val url = canonicalUrl.toHttpUrlOrNull() ?: return false
        val segments = url.pathSegments
        return url.host == "pin.it" || url.host == "redd.it" || url.host == "qr.ae" || url.host == "vm.tiktok.com" || url.host == "vt.tiktok.com" ||
            (url.host == "tiktok.com" && segments.size == 2 && segments[0] == "t") ||
            url.host == "fb.watch" || (url.host == "facebook.com" && segments.size == 3 && segments[0] == "share") ||
            (url.host == "reddit.com" && segments.size == 4 && segments[0] == "r" && segments[2] == "s")
    }

    private fun HttpUrl.params(): List<Pair<String, String?>> =
        (0 until querySize).map { queryParameterName(it) to queryParameterValue(it) }
}
