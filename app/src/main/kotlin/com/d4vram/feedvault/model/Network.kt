package com.d4vram.feedvault.model

/** Redes que FeedVault reconoce. WEB = cualquier otra URL (la cubre el extractor genérico). */
enum class Network {
    THREADS, INSTAGRAM, X, YOUTUBE, REDDIT, BLUESKY, PINTEREST, MASTODON, QUORA, WEB;

    // Vacío a propósito: permite extensiones como Network.fromCanonicalUrl(...) en otros archivos.
    companion object
}
