package com.d4vram.feedvault.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lo que el usuario hace con lo ya guardado (favorito, nota, borrar) y dónde están sus medios.
 * `mediaRoot` es el mismo que usa MediaDownloader: Room guarda rutas relativas (`12/0.jpg`).
 */
class VaultRepository(
    private val postDao: PostDao,
    private val mediaRoot: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun mediaFile(localPath: String): File = File(mediaRoot, localPath)

    suspend fun setFavorite(postId: Long, favorite: Boolean) = postDao.setFavorite(postId, favorite)

    suspend fun setArchived(postId: Long, archived: Boolean) = postDao.setArchived(postId, archived)

    suspend fun setCategory(postId: Long, categoryId: Long?) = postDao.setCategory(postId, categoryId)

    /** Una nota vacía o solo con espacios se guarda como «sin nota». */
    suspend fun setNote(postId: Long, note: String?) = postDao.setNote(postId, note?.trim()?.takeIf { it.isNotEmpty() })

    /** Texto pegado a mano en un post incompleto (Reddit sin API): sin red, entra en la búsqueda como el extraído. */
    suspend fun setText(postId: Long, text: String) = postDao.setText(postId, text.trim().takeIf { it.isNotEmpty() })

    suspend fun markOpened(postId: Long) = postDao.markOpened(postId, now())

    suspend fun trash(postId: Long) = postDao.trash(postId, now())

    suspend fun restore(postId: Long) = postDao.restore(postId)

    /** La condición se comprueba en el propio DELETE por si otra pantalla ya lo restauró. */
    suspend fun purge(postId: Long): Boolean {
        if (postDao.purge(postId) == 0) return false
        return withContext(Dispatchers.IO) { File(mediaRoot, postId.toString()).deleteRecursively() }
    }

    /** Borra el post (sus medios en Room caen en cascada) y después su carpeta de archivos. */
    suspend fun delete(postId: Long) {
        val post = postDao.getIncludingTrash(postId) ?: return
        postDao.delete(post)
        withContext(Dispatchers.IO) { File(mediaRoot, postId.toString()).deleteRecursively() }
    }

    /** Bytes que ocupan los medios de un post en el móvil. */
    suspend fun mediaBytes(postId: Long): Long = withContext(Dispatchers.IO) { sizeOf(File(mediaRoot, postId.toString())) }

    /** Bytes de todos los medios del archivo (subtítulo de la biblioteca). */
    suspend fun totalMediaBytes(): Long = withContext(Dispatchers.IO) { sizeOf(mediaRoot) }

    /** Desglose de Ajustes: imágenes (y GIF), vídeo y texto (la base de datos con su WAL). */
    suspend fun storage(dbFile: File): StorageBreakdown = withContext(Dispatchers.IO) {
        val bytes = postDao.storedMedia().groupBy { it.type == MediaType.VIDEO }
            .mapValues { (_, list) -> list.sumOf { mediaFile(it.localPath).length() } }
        val text = listOf("", "-wal", "-shm").sumOf { File(dbFile.path + it).length() }
        StorageBreakdown(images = bytes[false] ?: 0L, video = bytes[true] ?: 0L, text = text)
    }

    /**
     * Ajustes → Compresión: posts con algún vídeo en el móvil, los que más pesan primero. [isCompressible] lo da
     * VideoCompressor (lee el códec del archivo); se inyecta para poder probar esto sin MediaCodec.
     */
    suspend fun compressionCandidates(isCompressible: (File) -> Boolean): List<CompressionItem> = withContext(Dispatchers.IO) {
        postDao.observeAllWithMedia().first().mapNotNull { item ->
            val videos = item.media.filter { it.type == MediaType.VIDEO }.mapNotNull { m -> m.localPath?.let(::mediaFile)?.takeIf { it.isFile } }
            if (videos.isEmpty()) return@mapNotNull null
            CompressionItem(
                postId = item.post.id,
                title = item.post.title ?: item.post.text?.lineSequence()?.firstOrNull { it.isNotBlank() },
                network = item.post.network,
                videoBytes = videos.sumOf { it.length() },
                compressibleBytes = videos.filter(isCompressible).sumOf { it.length() },
                notWorthIt = videos.any(com.d4vram.feedvault.save.CompressionMath::notWorthIt),
            )
        }.sortedByDescending { it.videoBytes }
    }

    private fun sizeOf(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

data class StorageBreakdown(val images: Long, val video: Long, val text: Long) {
    val total get() = images + video + text
}

/** Una fila de Ajustes → Compresión. [done]: nada que comprimir (ya es HEVC, o [notWorthIt]: se intentó y ahorraba poco). */
data class CompressionItem(
    val postId: Long,
    val title: String?,
    val network: com.d4vram.feedvault.model.Network,
    val videoBytes: Long,
    val compressibleBytes: Long,
    val notWorthIt: Boolean = false,
) {
    val done get() = compressibleBytes == 0L
    val estimated get() = videoBytes - compressibleBytes + com.d4vram.feedvault.save.CompressionMath.estimate(compressibleBytes)
}
