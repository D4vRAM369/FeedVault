package com.d4vram.feedvault.save

import com.d4vram.feedvault.StoreCapabilities
import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.model.Network
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType as ContentType
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink

data class DownloadResult(val media: List<Media>, val failedCount: Int)

/** Descarga los medios de un post a `mediaRoot/<postId>/<posición>.<ext>`. Un medio roto no tumba al resto. */
class MediaDownloader(private val client: OkHttpClient, private val mediaRoot: File) {

    suspend fun download(postId: Long, network: Network, items: List<ExtractedMedia>): DownloadResult = withContext(Dispatchers.IO) {
        val folder = File(mediaRoot, postId.toString()).apply { mkdirs() }
        var failed = 0
        val media = items.mapIndexed { position, item ->
            val skip = item.type == MediaType.VIDEO && !StoreCapabilities.canDownloadVideo(network)
            val path = if (skip) null else fetch(item.url, folder, position).also { if (it == null) failed++ }
            Media(
                postId = postId, type = item.type, localPath = path, sourceUrl = item.url,
                width = item.width, height = item.height, durationMs = null, position = position,
            )
        }
        DownloadResult(media, failed)
    }

    /** Escribe a un `.part` y lo renombra al acabar: nunca queda un archivo a medias con nombre final. */
    private fun fetch(url: String, folder: File, position: Int): String? {
        val part = File(folder, "$position.part")
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return null
                part.sink().buffer().use { it.writeAll(response.body.source()) }
                val target = File(folder, "$position.${extension(response.body.contentType())}")
                if (!part.renameTo(target)) return null
                return target.path
            }
        } catch (e: IOException) {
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
