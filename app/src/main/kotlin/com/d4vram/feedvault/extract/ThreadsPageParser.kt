package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * Lee un post de Threads de la página ya pintada en el WebView de la captura visible (como Reddit, D-015).
 * No hace red. Threads mete los datos del post en `<script type="application/json">`: se busca el objeto
 * con el `code` del enlace (`/post/<code>`) y de ahí salen texto, autor, fecha, imágenes, vídeo y carrusel.
 */
object ThreadsPageParser {
    fun parse(html: String, code: String): ExtractedPost {
        val main = Jsoup.parse(html).select("script[type=application/json]").asSequence()
            .filter { "\"$code\"" in it.data() }
            .mapNotNull { runCatching { findPost(JSONObject(it.data()), code) }.getOrNull() }
            .firstOrNull() ?: throw ExtractionException("No Threads post on the page")
        val user = main.getJSONObject("user")
        val posts = listOf(main) + authorThread(main, user.optString("username"))
        val media = posts.flatMap(::media)
        return ExtractedPost(
            network = Network.THREADS,
            title = null,
            text = posts.mapNotNull(::text).joinToString("\n\n").ifBlank { null },
            authorName = user.optString("full_name").ifBlank { null },
            authorHandle = user.optString("username").ifBlank { null }?.let { "@$it" },
            publishedAt = main.optLong("taken_at").takeIf { it > 0 }?.let { it * 1000 },
            media = media,
            // Un tipo de medio que no se entiende (audio, encuesta…) deja el post como PARCIAL.
            complete = posts.all { it.optInt("media_type") in KNOWN_TYPES },
        )
    }

    /** El post es el objeto con ese `code` y fecha (`taken_at`); los relacionados de otras cuentas no la comparten. */
    private fun findPost(node: Any?, code: String): JSONObject? = when (node) {
        is JSONObject -> if (node.optString("code") == code && node.has("taken_at") && node.has("user")) node
            else node.keys().asSequence().firstNotNullOfOrNull { findPost(node.opt(it), code) }
        is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { findPost(node.opt(it), code) }
        else -> null
    }

    /**
     * Hilo del autor: la primera respuesta directa que es suya, y sus siguientes mientras siga siendo él.
     * ponytail: deducido de la forma de `direct_replies` sin cuenta; si en el móvil el hilo sale distinto, mirar `self_thread_info`.
     */
    private fun authorThread(main: JSONObject, author: String): List<JSONObject> {
        val edges = main.optJSONObject("text_post_app_info")?.optJSONObject("direct_replies")?.optJSONArray("edges") ?: return emptyList()
        for (i in 0 until edges.length()) {
            val chain = edges.optJSONObject(i)?.optJSONObject("node")?.optJSONObject("posts")?.optJSONArray("edges") ?: continue
            val nodes = (0 until chain.length()).mapNotNull { chain.optJSONObject(it)?.optJSONObject("node") }
            val mine = nodes.takeWhile { it.optJSONObject("user")?.optString("username") == author }
            if (mine.isNotEmpty()) return mine
        }
        return emptyList()
    }

    /** Fragmentos con los enlaces enteros (el texto visible los recorta); si no hay, el pie de foto. */
    private fun text(post: JSONObject): String? {
        val fragments = post.optJSONObject("text_post_app_info")?.optJSONObject("text_fragments")?.optJSONArray("fragments")
        val fromFragments = fragments?.let { f ->
            (0 until f.length()).joinToString("") { i ->
                val fr = f.getJSONObject(i)
                fr.optJSONObject("link_fragment")?.optString("uri")?.ifBlank { null } ?: fr.optString("plaintext")
            }
        }
        return fromFragments?.ifBlank { null } ?: post.optJSONObject("caption")?.optString("text")?.ifBlank { null }
    }

    private fun media(post: JSONObject): List<ExtractedMedia> {
        val carousel = post.optJSONArray("carousel_media")
        if (carousel != null && carousel.length() > 0) return (0 until carousel.length()).mapNotNull { single(carousel.getJSONObject(it)) }
        return listOfNotNull(single(post))
    }

    /** Vídeo: la primera versión (la de más calidad). Imagen: el primer candidato, que es el más grande. */
    private fun single(m: JSONObject): ExtractedMedia? {
        val w = m.optInt("original_width").takeIf { it > 0 }
        val h = m.optInt("original_height").takeIf { it > 0 }
        m.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
            ?.let { return ExtractedMedia(MediaType.VIDEO, it, w, h) }
        if (m.optInt("media_type") == TEXT_ONLY) return null // el avatar o la vista previa de un enlace no son medios del post
        val best = m.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0) ?: return null
        val url = best.optString("url").takeIf { it.startsWith("http") } ?: return null
        return ExtractedMedia(MediaType.IMAGE, url, best.optInt("width").takeIf { it > 0 } ?: w, best.optInt("height").takeIf { it > 0 } ?: h)
    }

    // media_type: 1 imagen, 2 vídeo, 8 carrusel, 19 solo texto.
    private const val TEXT_ONLY = 19
    private val KNOWN_TYPES = setOf(1, 2, 8, TEXT_ONLY)
}
