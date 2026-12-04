package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractedPost
import com.d4vram.feedvault.extract.ExtractionException
import com.d4vram.feedvault.extract.QuoraPageParser
import com.d4vram.feedvault.extract.RedditPageParser
import com.d4vram.feedvault.extract.ThreadsPageParser
import com.d4vram.feedvault.model.Network
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Guarda lo que el usuario capturó en la captura visible (D-015): el HTML de la página ya pintada.
 * Mismo camino que una extracción normal: medios a `filesDir/media/<postId>/`, estado OK o PARTIAL.
 * Las redes con captura y cómo se reconoce en cada una que el post ya está en pantalla viven aquí.
 */
class PageCapture(private val dao: PostDao, private val downloader: MediaDownloader) {
    suspend fun save(postId: Long, html: String): SaveStatus {
        val post = dao.getById(postId) ?: throw ExtractionException("Post deleted")
        val p = parse(post.network, post.canonicalUrl, html)
        val previous = dao.mediaFor(postId).mapNotNull { m -> m.localPath?.let { m.sourceUrl to it } }.toMap()
        val downloaded = downloader.download(postId, post.network, p.media, previous)
        dao.replaceMedia(postId, downloaded.media)
        val status = if (downloaded.failedCount > 0 || !p.complete) SaveStatus.PARTIAL else SaveStatus.OK
        dao.applyExtraction(postId, p.title, p.text, p.authorName, p.authorHandle, p.publishedAt, status)
        return status
    }

    companion object {
        fun supports(network: Network) = network == Network.REDDIT || network == Network.THREADS || network == Network.QUORA

        /** JavaScript que solo lee el DOM y devuelve true cuando el post ya está pintado. */
        fun readyScript(network: Network, url: String): String = when (network) {
            Network.THREADS -> "[...document.querySelectorAll('script[type=\"application/json\"]')].some(s => s.textContent.includes('\"${threadsCode(url)}\"'))"
            // Quora: cuando están sus datos estructurados. Mientras se ve el reto de Cloudflare, no.
            Network.QUORA -> "[...document.querySelectorAll('script[type=\"application/ld+json\"]')].some(s => s.textContent.includes('QAPage'))"
            else -> "document.querySelector('shreddit-post') !== null"
        }

        private fun parse(network: Network, url: String, html: String): ExtractedPost = when (network) {
            Network.THREADS -> ThreadsPageParser.parse(html, threadsCode(url) ?: throw ExtractionException("Not a post URL"))
            Network.QUORA -> QuoraPageParser.parse(html, url)
            else -> RedditPageParser.parse(html)
        }

        /** `threads.com/@usuario/post/<code>` → `<code>`. */
        private fun threadsCode(url: String): String? =
            url.toHttpUrlOrNull()?.pathSegments?.let { s -> s.indexOf("post").takeIf { it >= 0 }?.let { s.getOrNull(it + 1) } }
    }
}
