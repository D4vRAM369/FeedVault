package com.d4vram.feedvault.model

/**
 * Redes que FeedVault reconoce. WEB = cualquier otra URL (la cubre el extractor genérico).
 * LOCAL = archivo compartido sin enlace (vídeo o foto de otra app); se guarda como texto, el esquema v1 no cambia.
 */
enum class Network {
    THREADS, INSTAGRAM, X, YOUTUBE, REDDIT, BLUESKY, PINTEREST, MASTODON, QUORA, TIKTOK, FACEBOOK, WEB, LOCAL;

    companion object
}

private val PINTEREST_HOST = Regex("""(^|\.)pinterest\.[a-z.]+$""")

/**
 * Red de una URL ya canónica (sin www., twitter→x…). Mastodon no tiene host fijo:
 * cae en WEB hasta que su extractor lo detecte por la API de la instancia.
 */
fun Network.Companion.fromCanonicalUrl(url: String): Network {
    val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
    fun on(vararg domains: String) = domains.any { host == it || host.endsWith(".$it") }
    return when {
        on("threads.com") -> Network.THREADS
        on("instagram.com") -> Network.INSTAGRAM
        on("x.com") -> Network.X
        on("youtube.com", "youtu.be") -> Network.YOUTUBE
        on("reddit.com", "redd.it") -> Network.REDDIT
        on("bsky.app") -> Network.BLUESKY
        on("pin.it") || PINTEREST_HOST.containsMatchIn(host) -> Network.PINTEREST
        on("quora.com", "qr.ae") -> Network.QUORA // qr.ae: enlace corto de la app de Quora
        on("tiktok.com") -> Network.TIKTOK // también vm.tiktok.com (enlaces cortos)
        on("facebook.com", "fb.watch") -> Network.FACEBOOK
        else -> Network.WEB
    }
}
