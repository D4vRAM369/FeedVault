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

/** [keptCount]: medios que ya estaban en disco y no se bajaron otra vez. */
data class DownloadResult(val media: List<Media>, val failedCount: Int, val keptCount: Int = 0)

/** Une un vídeo sin sonido y su pista de audio en un mp4. false si no se pudo (el vídeo se queda mudo). */
fun interface AudioMuxer {
    fun mux(video: File, audio: File, out: File): Boolean
}

enum class VideoPolicy { DOWNLOAD, DEFER, SKIP }

/** Tope por medio, compartido con yt-dlp. 300 MB ≈ 20-25 min de YouTube a 720p30; con 50 casi ningún vídeo largo entraba. */
const val MAX_MEDIA_MB = 300

/**
 * Descarga los medios de un post a `mediaRoot/<postId>/<posición>.<ext>`. Un medio roto no tumba al resto.
 * En la base de datos se guarda la ruta RELATIVA (`12/0.jpg`): sobrevive a cambios de usuario,
 * de applicationId y a importar un backup en otro móvil. Para abrirla, [file].
 */
class MediaDownloader(
    private val client: OkHttpClient,
    private val mediaRoot: File,
    // ponytail: tope fijo; hacerlo ajustable en Ajustes si 300 MB se queda corto o largo.
    private val maxBytes: Long = MAX_MEDIA_MB * 1024L * 1024,
    private val muxer: AudioMuxer? = null,
    /** Carpeta donde otra herramienta (yt-dlp) deja archivos ya bajados: solo de aquí se aceptan URLs `file:`. */
    private val localRoot: File? = null,
    /** Qué hacer ahora con un vídeo según los ajustes y la red (D-028). */
    private val videoPolicy: () -> VideoPolicy = { VideoPolicy.DOWNLOAD },
) {
    fun file(localPath: String) = File(mediaRoot, localPath)

    /**
     * @param existing sourceUrl → ruta relativa de una descarga anterior. Si al reintentar un medio
     *   ya no se puede bajar (el original se borró), se conserva la copia que ya teníamos.
     *   ponytail: si el orden del carrusel cambia, una descarga nueva puede pisar el archivo de una
     *   posición antigua; nombrar por hash de la URL si eso llega a pasar.
     * @param kept posición → (tipo, ruta relativa) de lo ya guardado. Si en esa posición hay un archivo del mismo tipo,
     *   se queda tal cual y no se baja (Regenerar medios solo recupera lo que falta). Las URL de los CDN caducan y
     *   cambian, por eso va por posición y no por URL.
     */
    suspend fun download(
        postId: Long,
        network: Network,
        items: List<ExtractedMedia>,
        existing: Map<String, String> = emptyMap(),
        kept: Map<Int, Pair<MediaType, String>> = emptyMap(),
    ): DownloadResult = withContext(Dispatchers.IO) {
        val folder = File(mediaRoot, postId.toString())
        var failed = 0
        var reused = 0
        val policy = if (items.any { it.type == MediaType.VIDEO }) videoPolicy() else VideoPolicy.DOWNLOAD
        val media = items.mapIndexed { position, item ->
            val video = item.type == MediaType.VIDEO
            // Vídeos apagados en Ajustes (o la tienda no lo permite): no es un fallo, el post queda con lo demás.
            val skip = video && (!StoreCapabilities.canDownloadVideo(network) || policy == VideoPolicy.SKIP)
            // Solo Wi-Fi y con datos móviles: queda pendiente (PARCIAL) para «Regenerar medios» con Wi-Fi.
            // Un archivo que ya bajó yt-dlp (`file:`) se acepta igual: esos datos ya se gastaron.
            val deferred = video && policy == VideoPolicy.DEFER && !item.url.startsWith("file:")
            val keep = kept[position]?.takeIf { (type, path) -> type == item.type && file(path).exists() }?.second
            val path = if (keep != null) keep.also { reused++ } else if (skip) null else if (deferred) existing[item.url] ?: null.also { failed++ } else {
                fetch(item.url, folder, "$position") { SaveProgress.set(postId, (position + it) / items.size) }?.let { name -> withAudio(item, folder, name, position); "$postId/$name" }
                    ?: existing[item.url]
                    ?: null.also { failed++ }
            }
            Media(
                postId = postId, type = item.type, localPath = path, sourceUrl = item.url,
                width = item.width, height = item.height, durationMs = null, position = position,
            )
        }
        DownloadResult(media, failed, reused)
    }

    /** Baja la primera pista de audio que exista y la une al vídeo, que se reemplaza. Si algo falla, queda mudo. */
    private suspend fun withAudio(item: ExtractedMedia, folder: File, name: String, position: Int) {
        val muxer = muxer ?: return
        if (item.audioUrls.isEmpty()) return
        val audio = item.audioUrls.firstNotNullOfOrNull { fetch(it, folder, "$position-audio") }?.let { File(folder, it) } ?: return
        val video = File(folder, name)
        val out = File(folder, "$position.mux")
        try {
            if (muxer.mux(video, audio, out)) out.renameTo(video)
        } finally {
            audio.delete()
            out.delete()
        }
    }

    /**
     * Escribe a un `.part` y lo renombra al acabar: nunca queda un archivo a medias con nombre final.
     * Devuelve el nombre del archivo, o null si falla (URL no http, HTTP de error, red, demasiado grande).
     */
    private suspend fun fetch(url: String, folder: File, base: String, progress: (Float) -> Unit = {}): String? {
        if (url.startsWith("file:")) return moveLocal(url, folder, base)
        val part = File(folder, "$base.part")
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
                        if (body.contentLength() > 0) progress(total.toFloat() / body.contentLength())
                        sink.write(chunk, read)
                    }
                }
                val target = File(folder, "$base.${extension(body.contentType())}")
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

    /**
     * Archivo que ya bajó yt-dlp: se mueve, no se copia. Solo desde [localRoot]: una página web podría
     * poner `file:///…/feedvault.db` como imagen y nos llevaríamos la base de datos a la carpeta de medios.
     */
    private fun moveLocal(url: String, folder: File, base: String): String? {
        val root = localRoot?.canonicalFile ?: return null
        val source = runCatching { File(java.net.URI(url)).canonicalFile }.getOrNull() ?: return null
        if (!source.path.startsWith(root.path + File.separator) || !source.isFile || source.length() > maxBytes) return null
        folder.mkdirs()
        val target = File(folder, "$base.${source.extension.ifEmpty { "bin" }}")
        return if (source.renameTo(target)) target.name else null
    }

    private fun extension(type: ContentType?): String = when (val sub = type?.subtype) {
        null -> "bin"
        "jpeg" -> "jpg"
        "quicktime" -> "mov"
        else -> sub.filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
    }
}
