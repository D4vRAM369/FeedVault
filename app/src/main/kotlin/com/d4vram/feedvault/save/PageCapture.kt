package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractedPost
import com.d4vram.feedvault.extract.ExtractionException
import com.d4vram.feedvault.extract.QuoraPageParser
import com.d4vram.feedvault.extract.RedditPageParser
import com.d4vram.feedvault.extract.ThreadsPageParser
import com.d4vram.feedvault.extract.XPageParser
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
        // Artículo de X: entero, como Reddit o Quora. El tuit sale del texto que ya dejó el CDN (antes del «## título»).
        val xArticle = if (post.network == Network.X) XPageParser.article(html, post.text?.substringBefore("\n\n## ")) else null
        if (post.network == Network.X && xArticle == null) return saveXText(postId, html)
        adoptThreadsPostUrl(post, pageUrl)
        val p = xArticle ?: parse(post.network, pageUrl?.takeIf { post.network == Network.QUORA || post.network == Network.THREADS } ?: post.canonicalUrl, html)
        val previous = dao.mediaFor(postId).mapNotNull { m -> m.localPath?.let { m.sourceUrl to it } }.toMap()
        val downloaded = downloader.download(postId, post.network, p.media, previous)
        dao.replaceMedia(postId, downloaded.media)
        val status = if (downloaded.failedCount > 0 || !p.complete) SaveStatus.PARTIAL else SaveStatus.OK
        dao.applyExtraction(postId, p.title, com.d4vram.feedvault.extract.UiChrome.strip(p.text), p.authorName, p.authorHandle, p.publishedAt, status, p.flair)
        // La página entera dice que el post no tiene texto (solo imagen): se quita el que hubiera, que era de otro (error #25).
        if (p.complete && p.text == null) dao.clearText(postId)
        return status
    }

    /**
     * X: solo el texto (el CDN de embeds lo corta en los tuits largos); los medios del CDN se quedan. Queda OK si no
     * falta ningún medio ni es un artículo de X (la página solo trae su enlace).
     * ponytail: un vídeo solo HLS que el CDN no dio no cuenta como medio que falta; con contador de medios en Room si molesta.
     */
    private suspend fun saveXText(postId: Long, html: String): SaveStatus {
        val text = com.d4vram.feedvault.extract.UiChrome.strip(XPageParser.text(html)) ?: throw ExtractionException("Post not on page")
        dao.setText(postId, text)
        val missing = dao.mediaFor(postId).any { it.localPath == null }
        val status = if (missing || "x.com/i/article/" in text) SaveStatus.PARTIAL else SaveStatus.OK
        dao.setStatus(postId, status, null)
        return status
    }

    /**
     * `threads.com/share/<id>` no dice qué post es y sí quién lo compartió (Threads enseña «Únete a <nombre>»):
     * en cuanto la captura llega a `/@usuario/post/<código>`, el post se guarda con esa URL y sin el título «Threads»
     * que le puso el extractor genérico. Si ese post ya estaba guardado, este se queda como está.
     */
    private suspend fun adoptThreadsPostUrl(post: com.d4vram.feedvault.data.Post, pageUrl: String?) {
        if (post.network != Network.THREADS || post.canonicalUrl.toHttpUrlOrNull()?.pathSegments?.firstOrNull() != "share") return
        val real = pageUrl?.let(UrlNormalizer::canonicalize)?.takeIf { threadsCode(it) != null } ?: return
        if (dao.findByUrl(real) == null) dao.adoptPostUrl(post.id, real)
    }

    companion object {
        fun supports(network: Network) = network == Network.REDDIT || network == Network.THREADS || network == Network.QUORA

        /**
         * Pulsa «Rechazar cookies no necesarias» si está a la vista. Solo X: ahí siempre aparece y es la opción
         * más privada. Quora no: allí la elección se le deja al usuario y se recuerda (errores #23–#25).
         */
        fun consentScript(network: Network): String? = if (network != Network.X) null else
            "(() => { const b = [...document.querySelectorAll('button, [role=\"button\"]')].find(e => " +
                "/^(rechazar cookies no necesarias|refuse non-essential cookies|reject non-essential cookies)$/i.test(e.textContent.trim())); " +
                "if (b) b.click(); return b !== undefined })()"

        /** Redes que guardan por su API y solo usan la captura para completar el texto recortado (tuits largos de X). */
        fun completesText(network: Network) = network == Network.X

        /** JavaScript que solo lee el DOM y devuelve true cuando el post ya está pintado. */
        fun readyScript(network: Network): String = when (network) {
            // El código sale de donde está la página ahora: un enlace `threads.com/share/…` acaba en `/@usuario/post/<código>`.
            Network.THREADS -> "(() => { const m = location.pathname.match(/\\/post\\/([^/]+)/); " +
                "return m !== null && [...document.querySelectorAll('script[type=\"application/json\"]')].some(s => s.textContent.includes('\"' + m[1] + '\"')) })()"
            // Quora: con sus datos estructurados (pregunta) o, en una publicación, su og:title. Durante el reto de Cloudflare, ninguno.
            // Y sin el banner de cookies a la vista: si se guardara antes, la ventana se cierra sin que el usuario
            // pueda elegir y el banner vuelve la próxima vez (error #25). Nunca se pulsa por él.
            Network.QUORA -> "document.readyState === 'complete' && !document.title.startsWith('Just a moment') && " +
                "!['#onetrust-banner-sdk', '#onetrust-pc-sdk'].some(s => { const e = document.querySelector(s); " +
                "if (!e) return false; const c = getComputedStyle(e); " +
                "return c.display !== 'none' && c.visibility !== 'hidden' && c.opacity !== '0' && e.getClientRects().length > 0 }) && " +
                "([...document.querySelectorAll('script[type=\"application/ld+json\"]')].some(s => s.textContent.includes('QAPage')) || " +
                "document.querySelector('meta[property=\"og:title\"]') !== null)"
            // Web de escritorio (data-testid) o la móvil, que pone el tuit entero en un h1 «Nombre en X: "texto"».
            // Artículo: el h1 es su título; listo cuando el cuerpo ya tiene texto (se pinta después que el tuit).
            Network.X -> "document.querySelector('article [data-testid=\"tweetText\"]') !== null || " +
                "[...document.querySelectorAll('h1')].some(h => h.textContent.includes('X: \"')) || " +
                "(document.querySelector('[data-article-part=\"body\"]')?.innerText.trim().length ?? 0) > 0"
            // Reddit: página normal o la «Lite» que sirve a algunas visitas.
            else -> "document.querySelector('shreddit-post, article[data-post-lite]') !== null"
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
