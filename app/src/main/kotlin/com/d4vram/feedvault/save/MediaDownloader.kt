package com.d4vram.feedvault.save

import com.d4vram.feedvault.StoreCapabilities
import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.model.Network
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import okhttp3.MediaType as ContentType
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.buffer
import okio.sink

data class DownloadResult(val media: List<Media>, val failedCount: Int)

/**
 * Descarga los medios de un post a `mediaRoot/<postId>/<posición>.<ext>`. Un medio roto no tumba al resto.
 * En la base de datos se guarda la ruta RELATIVA (`12/0.jpg`): sobrevive a cambios de usuario,
 * de applicationId y a importar un backup en otro móvil. Para abrirla, [file].
 */
class MediaDownloader(
    private val client: OkHttpClient,
    private val mediaRoot: File,
    // ponytail: tope fijo hasta la fase de vídeo (calidad 720p, solo Wi-Fi, ajustes).
    private val maxBytes: Long = 50L * 1024 * 1024,
) {
    fun file(localPath: String) = File(mediaRoot, localPath)

    /**
     * @param existing sourceUrl → ruta relativa de una descarga anterior. Si al reintentar un medio
     *   ya no se puede bajar (el original se borró), se conserva la copia que ya teníamos.
     *   ponytail: si el orden del carrusel cambia, una descarga nueva puede pisar el archivo de una
     *   posición antigua; nombrar por hash de la URL si eso llega a pasar.
     */
    suspend fun download(
        postId: Long,
        network: Network,
        items: List<ExtractedMedia>,
        existing: Map<String, String> = emptyMap(),
    ): DownloadResult = withContext(Dispatchers.IO) {
        val folder = File(mediaRoot, postId.toString())
        var failed = 0
        val media = items.mapIndexed { position, item ->
            val skip = item.type == MediaType.VIDEO && !StoreCapabilities.canDownloadVideo(network)
            val path = if (skip) null else {
                fetch(item.url, folder, position)?.let { "$postId/$it" }
                    ?: existing[item.url]
                    ?: null.also { failed++ }
            }
            Media(
                postId = postId, type = item.type, localPath = path, sourceUrl = item.url,
                width = item.width, height = item.height, durationMs = null, position = position,
            )
        }
        DownloadResult(media, failed)
    }

    /**
     * Escribe a un `.part` y lo renombra al acabar: nunca queda un archivo a medias con nombre final.
     * Devuelve el nombre del archivo, o null si falla (URL no http, HTTP de error, red, demasiado grande).
     */
    private suspend fun fetch(url: String, folder: File, position: Int): String? {
        val part = File(folder, "$position.part")
        try {
            val call = client.newCall(Request.Builder().url(url).build())
            call.execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body.contentLength() > maxBytes) return null
                folder.mkdirs()
                var total = 0L
                part.sink().buffer().use { sink ->
                    val source = body.source()
                    val chunk = Buffer()
                    while (true) {
                        // Si WorkManager para el trabajo, se deja de escribir en el siguiente bloque.
                        currentCoroutineContext().ensureActive()
                        val read = source.read(chunk, 64 * 1024)
                        if (read == -1L) break
                        total += read
                        if (total > maxBytes) return null
                        sink.write(chunk, read)
                    }
                }
                val target = File(folder, "$position.${extension(body.contentType())}")
                return if (part.renameTo(target)) target.name else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // IOException de red, o IllegalArgumentException de una URL data:/ftp:/…
            return null
        } finally {
            part.delete()
        }
    }

    private fun extension(type: ContentType?): String = when (val sub = type?.subtype) {
        null -> "bin"
        "jpeg" -> "jpg"
        "quicktime" -> "mov"
        else -> sub.filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
    }
}
