package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import kotlin.coroutines.cancellation.CancellationException

/** Saca el contenido de un post a partir de su URL canónica. Uno por red, aislados entre sí. */
interface Extractor {
    val network: Network
    fun canHandle(url: String): Boolean
    suspend fun extract(url: String): ExtractedPost
}

data class ExtractedPost(
    val network: Network,
    val title: String?,
    val text: String?,
    val authorName: String?,
    val authorHandle: String?,
    val publishedAt: Long?,
    val media: List<ExtractedMedia>,
    /** URL tras las redirecciones, si el extractor la conoce. */
    val resolvedUrl: String? = null,
    /** false si el extractor sabe que falta algo (texto recortado, vídeo sin audio): el post queda PARTIAL. */
    val complete: Boolean = true,
    /** Etiqueta de la comunidad (flair de Reddit). */
    val flair: String? = null,
    /** La web contestó con un reto anti-bots (Cloudflare, Vercel): solo un navegador lo pasa. */
    val antibot: Boolean = false,
)

/** [audioUrls]: vídeo sin sonido con el audio aparte (Reddit); el primero que exista se une al vídeo. */
data class ExtractedMedia(
    val type: MediaType,
    val url: String,
    val width: Int? = null,
    val height: Int? = null,
    val audioUrls: List<String> = emptyList(),
)

/** Fallo definitivo (404, tipo no soportado…). Un IOException, en cambio, es temporal y se reintenta. */
class ExtractionException(message: String) : Exception(message)

/** [bySpecific]: respondió el extractor de la red. [fallbackReason]: por qué falló, si cayó al genérico. */
data class RegistryResult(
    val post: ExtractedPost,
    val usedFallback: Boolean,
    val bySpecific: Boolean = false,
    val fallbackReason: String? = null,
)

/** Elige el extractor de la red; si falla o no hay ninguno, responde el genérico. */
class ExtractorRegistry(private val specific: List<Extractor>, private val generic: Extractor) {
    /**
     * Prueba en orden los específicos que aceptan la URL (Instagram: su página de incrustar y luego yt-dlp); si fallan todos, el genérico.
     * Un resultado incompleto deja probar al siguiente (reel cuya página de incrustar no trae el vídeo); si nadie lo mejora, se queda.
     */
    suspend fun extract(url: String): RegistryResult {
        val candidates = specific.filter { it.canHandle(url) }
        if (candidates.isEmpty()) return RegistryResult(generic.extract(url), usedFallback = false)
        var reason = ""
        var partial: ExtractedPost? = null
        for ((i, extractor) in candidates.withIndex()) {
            try {
                val post = extractor.extract(url)
                if (post.complete || i == candidates.lastIndex) return RegistryResult(post, usedFallback = false, bySpecific = true)
                partial = partial ?: post
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reason = e.message ?: e.javaClass.simpleName // el último es el más completo (yt-dlp, si estaba)
            } catch (e: LinkageError) {
                // Una librería que no carga (R8 rompió commons-compress en yt-dlp, error #21) no debe tumbar el
                // guardado: sin esto el Error se escapa del worker y el post se queda PENDIENTE para siempre.
                reason = e.javaClass.simpleName
            }
        }
        partial?.let { return RegistryResult(it, usedFallback = false, bySpecific = true) }
        val post = try {
            generic.extract(url)
        } catch (e: ExtractionException) {
            // Fallan los dos: el motivo del específico (yt-dlp…) es el que explica algo; va delante.
            // yt-dlp explica de más (FAQ, cookies, «report this issue»): basta su primera frase.
            throw ExtractionException("${reason.substringBefore(". ")} · ${e.message}")
        }
        return RegistryResult(post, usedFallback = true, fallbackReason = reason)
    }
}
