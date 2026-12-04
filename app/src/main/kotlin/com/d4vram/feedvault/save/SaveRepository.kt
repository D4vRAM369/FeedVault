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
        val url = UrlNormalizer.firstUrl(sharedText)?.let(UrlNormalizer::canonicalize) ?: return SaveOutcome.NoUrl
        postDao.findByUrl(url)?.let { return SaveOutcome.AlreadySaved(it.id) }
        val id = postDao.insertOrGetId(
            Post(
                canonicalUrl = url, network = Network.fromCanonicalUrl(url), title = null, text = null,
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
                savedAt = now(), status = SaveStatus.PENDING, failureReason = null, categoryId = null,
            ),
        )
        ExtractWorker.enqueue(workManager, id, ExistingWorkPolicy.KEEP)
        return SaveOutcome.Enqueued(id)
    }

    suspend fun retry(postId: Long) {
        val post = postDao.getById(postId) ?: return
        postDao.update(post.copy(status = SaveStatus.PENDING, failureReason = null))
        ExtractWorker.enqueue(workManager, postId, ExistingWorkPolicy.REPLACE)
    }
}
