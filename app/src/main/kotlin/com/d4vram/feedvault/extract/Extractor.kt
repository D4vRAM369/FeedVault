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
)

data class ExtractedMedia(val type: MediaType, val url: String, val width: Int? = null, val height: Int? = null)

/** Fallo definitivo (404, tipo no soportado…). Un IOException, en cambio, es temporal y se reintenta. */
class ExtractionException(message: String) : Exception(message)

data class RegistryResult(val post: ExtractedPost, val usedFallback: Boolean)

/** Elige el extractor de la red; si falla o no hay ninguno, responde el genérico. */
class ExtractorRegistry(private val specific: List<Extractor>, private val generic: Extractor) {
    suspend fun extract(url: String): RegistryResult {
        val extractor = specific.firstOrNull { it.canHandle(url) }
            ?: return RegistryResult(generic.extract(url), usedFallback = false)
        return try {
            RegistryResult(extractor.extract(url), usedFallback = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RegistryResult(generic.extract(url), usedFallback = true)
        }
    }
}
