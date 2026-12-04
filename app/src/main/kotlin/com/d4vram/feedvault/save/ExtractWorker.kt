package com.d4vram.feedvault.save

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.data.SaveStatus
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Extrae un post en segundo plano: texto y medios. WorkManager lo retoma aunque se cierre la app
 * o se vaya la red. Tres intentos; si el último falla, el post queda FAILED pero nunca se pierde.
 */
class ExtractWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as FeedVaultApp).container
        val dao = container.postDao
        val post = dao.getById(inputData.getLong(KEY_POST_ID, -1)) ?: return Result.failure()

        return try {
            val extracted = container.registry.extract(post.canonicalUrl)
            val downloaded = container.mediaDownloader.download(post.id, post.network, extracted.post.media)
            dao.replaceMedia(post.id, downloaded.media)
            val p = extracted.post
            dao.update(
                post.copy(
                    title = p.title, text = p.text, authorName = p.authorName, authorHandle = p.authorHandle,
                    publishedAt = p.publishedAt, failureReason = null,
                    status = if (extracted.usedFallback || downloaded.failedCount > 0) SaveStatus.PARTIAL else SaveStatus.OK,
                ),
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Cualquier fallo (red caída, 404, HTML raro) se reintenta; al tercero se da por perdido.
            if (runAttemptCount < MAX_ATTEMPTS - 1) return Result.retry()
            dao.update(post.copy(status = SaveStatus.FAILED, failureReason = e.message ?: e.javaClass.simpleName))
            Result.success()
        }
    }

    companion object {
        const val KEY_POST_ID = "postId"
        private const val MAX_ATTEMPTS = 3

        fun enqueue(workManager: WorkManager, postId: Long, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<ExtractWorker>()
                .setInputData(workDataOf(KEY_POST_ID to postId))
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork("extract-$postId", policy, request)
        }
    }
}
