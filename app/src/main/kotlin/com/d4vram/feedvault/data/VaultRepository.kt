package com.d4vram.feedvault.data

import kotlinx.coroutines.Dispatchers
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

    /** Una nota vacía o solo con espacios se guarda como «sin nota». */
    suspend fun setNote(postId: Long, note: String?) = postDao.setNote(postId, note?.trim()?.takeIf { it.isNotEmpty() })

    suspend fun markOpened(postId: Long) = postDao.markOpened(postId, now())

    /** Borra el post (sus medios en Room caen en cascada) y después su carpeta de archivos. */
    suspend fun delete(postId: Long) {
        val post = postDao.getById(postId) ?: return
        postDao.delete(post)
        withContext(Dispatchers.IO) { File(mediaRoot, postId.toString()).deleteRecursively() }
    }

    /** Bytes que ocupan los medios de un post en el móvil. */
    suspend fun mediaBytes(postId: Long): Long = withContext(Dispatchers.IO) { sizeOf(File(mediaRoot, postId.toString())) }

    /** Bytes de todos los medios del archivo (subtítulo de la biblioteca). */
    suspend fun totalMediaBytes(): Long = withContext(Dispatchers.IO) { sizeOf(mediaRoot) }

    private fun sizeOf(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
