package com.d4vram.feedvault.data

import androidx.room.withTransaction
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal fun Media.canRemoveCopy(): Boolean = localPath != null &&
    (!sourceUrl.startsWith("file:") || Regex("/ytdlp/[a-fA-F0-9-]{36}/").containsMatchIn(sourceUrl))

internal data class Copy(val media: Media, val bytes: Long, val modified: Long)
internal data class CopyGroup(val post: Post, val video: Boolean, val copies: List<Copy>) {
    val bytes = copies.sumOf { it.bytes }
}
internal data class Temporary(val file: File, val bytes: Long, val modified: Long)
internal data class CleanupPlan(val groups: List<CopyGroup>, val temporary: List<Temporary>)

internal class StorageCleanup(private val db: FeedVaultDatabase, private val root: File, private val cache: File) {
    private val dao = db.postDao()

    internal fun copy(m: Media): Copy? {
        val path = m.localPath ?: return null
        // yt-dlp también usa file:, pero las importaciones personales van a ytdlp/shared.
        if (!m.canRemoveCopy()) return null
        val file = File(root, path)
        if (file.parentFile != File(root, m.postId.toString()) || file.canonicalFile != file || !file.isFile) return null
        return Copy(m, file.length(), file.lastModified()).takeIf { it.bytes > 0 }
    }

    private fun temporary(): List<Temporary> {
        val before = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        val exports = File(cache, "share")
        val partials = root.listFiles().orEmpty().filter { it.name.toLongOrNull() != null && it.canonicalFile == it }
            .flatMap { it.listFiles().orEmpty().filter { f -> f.extension == "part" } }
        return (partials + exports.listFiles().orEmpty()).filter {
            it.isFile && it.canonicalFile == it && it.lastModified() in 1 until before && it.length() > 0
        }.map { Temporary(it, it.length(), it.lastModified()) }
    }

    suspend fun scan() = withContext(Dispatchers.IO) {
        val groups = dao.observeAllWithMedia().first().filter {
            it.post.network != Network.LOCAL && it.post.status in listOf(SaveStatus.OK, SaveStatus.PARTIAL)
        }.flatMap { item ->
            item.media.mapNotNull(::copy).groupBy { it.media.type == MediaType.VIDEO }
                .map { (video, copies) -> CopyGroup(item.post, video, copies) }
        }.sortedByDescending { it.bytes }
        CleanupPlan(groups, temporary())
    }

    suspend fun clearTemporary(selected: List<Temporary>) = withContext(Dispatchers.IO) {
        val current = temporary().toSet()
        selected.sumOf { if (it in current && it.file.delete()) it.bytes else 0L }
    }

    suspend fun remove(selected: List<Copy>, fromTrash: Boolean = false) = withContext(Dispatchers.IO) {
        selected.sumOf { original ->
            val m = original.media
            try {
                db.withTransaction {
                    val post = dao.getIncludingTrash(m.postId) ?: return@withTransaction 0L
                    if ((post.trashedAt != null) != fromTrash || post.network == Network.LOCAL || post.status !in listOf(SaveStatus.OK, SaveStatus.PARTIAL) ||
                        original != copy(m) || dao.detachCopy(m.id, m.postId, m.localPath!!, m.sourceUrl) != 1
                    ) return@withTransaction 0L
                    dao.markMissingCopy(m.postId)
                    // Si el sistema rechaza el borrado, Room revierte también el cambio de ruta.
                    if (!File(root, requireNotNull(m.localPath)).delete()) throw IOException("Could not remove copy")
                    original.bytes
                }
            } catch (_: IOException) { 0L }
        }
    }
}
