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
    /** [pageUrl]: dónde acabó el WebView (un enlace corto qr.ae solo dice qué respuesta es tras redirigir). */
    suspend fun save(postId: Long, html: String, pageUrl: String? = null): SaveStatus {
        val post = dao.getById(postId) ?: throw ExtractionException("Post deleted")
        val p = parse(post.network, pageUrl?.takeIf { post.network == Network.QUORA } ?: post.canonicalUrl, html)
        val previous = dao.mediaFor(postId).mapNotNull { m -> m.localPath?.let { m.sourceUrl to it } }.toMap()
        val downloaded = downloader.download(postId, post.network, p.media, previous)
        dao.replaceMedia(postId, downloaded.media)
        val status = if (downloaded.failedCount > 0 || !p.complete) SaveStatus.PARTIAL else SaveStatus.OK
        dao.applyExtraction(postId, p.title, p.text, p.authorName, p.authorHandle, p.publishedAt, status)
        // La página entera dice que el post no tiene texto (solo imagen): se quita el que hubiera, que era de otro (error #25).
        if (p.complete && p.text == null) dao.clearText(postId)
        return status
    }

    companion object {
        fun supports(network: Network) = network == Network.REDDIT || network == Network.THREADS || network == Network.QUORA

        /** JavaScript que solo lee el DOM y devuelve true cuando el post ya está pintado. */
        fun readyScript(network: Network, url: String): String = when (network) {
            Network.THREADS -> "[...document.querySelectorAll('script[type=\"application/json\"]')].some(s => s.textContent.includes('\"${threadsCode(url)}\"'))"
            // Quora: con sus datos estructurados (pregunta) o, en una publicación, su og:title. Durante el reto de Cloudflare, ninguno.
            // Y sin el banner de cookies a la vista: si se guardara antes, la ventana se cierra sin que el usuario
            // pueda elegir y el banner vuelve la próxima vez (error #25). Nunca se pulsa por él.
            Network.QUORA -> "document.readyState === 'complete' && !document.title.startsWith('Just a moment') && " +
                "!['#onetrust-banner-sdk', '#onetrust-pc-sdk'].some(s => { const e = document.querySelector(s); " +
                "if (!e) return false; const c = getComputedStyle(e); " +
                "return c.display !== 'none' && c.visibility !== 'hidden' && c.opacity !== '0' && e.getClientRects().length > 0 }) && " +
                "([...document.querySelectorAll('script[type=\"application/ld+json\"]')].some(s => s.textContent.includes('QAPage')) || " +
                "document.querySelector('meta[property=\"og:title\"]') !== null)"
            else -> "document.querySelector('shreddit-post') !== null"
        }

        /**
         * Despliega lo recortado y fuerza la carga de imágenes perezosas; devuelve la longitud del texto para saber
         * cuándo deja de crecer. Nunca hace clic en nada del banner de cookies (la elección es del usuario).
         */
        fun expandScript(network: Network): String? = when (network) {
            Network.QUORA -> """(() => {
                const banner = '#onetrust-consent-sdk, [id*="onetrust"], [role="dialog"], [aria-modal="true"]';
                [...document.querySelectorAll('div, span, button, a')]
                    .filter(e => e.children.length === 0 && /^(\((more|más)\)|continue reading|seguir leyendo|continuar leyendo)$/i.test(e.textContent.trim()))
                    .filter(e => !e.closest(banner))
                    .forEach(e => e.click());
                window.scrollTo(0, document.body.scrollHeight);
                return document.body.innerText.length;
            })()"""
            else -> null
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
