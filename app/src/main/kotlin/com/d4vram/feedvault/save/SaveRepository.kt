package com.d4vram.feedvault.save

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl

sealed interface SaveOutcome {
    data object NoUrl : SaveOutcome
    data class AlreadySaved(val postId: Long) : SaveOutcome
    data class Enqueued(val postId: Long) : SaveOutcome
}

/** Lo que pasa al compartir: guardar el post al instante como PENDING y encargar la extracción. */
class SaveRepository(
    private val postDao: PostDao,
    private val workManager: WorkManager,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun save(sharedText: String): SaveOutcome {
        val shared = UrlNormalizer.firstUrl(sharedText) ?: return SaveOutcome.NoUrl
        val url = UrlNormalizer.canonicalize(shared) ?: return SaveOutcome.NoUrl
        postDao.findByUrl(url)?.let { existing ->
            // Compartirlo otra vez lo «despierta»: un PENDING huérfano (proceso muerto antes de encolar)
            // se encola (KEEP no duplica si ya estaba) y un FAILED se reintenta.
            when (existing.status) {
                SaveStatus.PENDING -> ExtractWorker.enqueue(workManager, existing.id, ExistingWorkPolicy.KEEP)
                SaveStatus.FAILED -> retry(existing.id)
                SaveStatus.OK, SaveStatus.PARTIAL -> Unit
            }
            return SaveOutcome.AlreadySaved(existing.id)
        }
        val id = postDao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = shared, network = Network.fromCanonicalUrl(url), title = null, text = null,
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
                savedAt = now(), status = SaveStatus.PENDING, failureReason = null, categoryId = null,
            ),
        )
        ExtractWorker.enqueue(workManager, id, ExistingWorkPolicy.KEEP)
        return SaveOutcome.Enqueued(id)
    }

    suspend fun retry(postId: Long) {
        postDao.setStatus(postId, SaveStatus.PENDING, null)
        ExtractWorker.enqueue(workManager, postId, ExistingWorkPolicy.REPLACE)
    }
}
