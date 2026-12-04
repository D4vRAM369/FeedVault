package com.d4vram.feedvault.save

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.model.fromCanonicalUrl
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SaveOutcome {
    data object NoUrl : SaveOutcome
    data class AlreadySaved(val postId: Long) : SaveOutcome
    data class Enqueued(val postId: Long) : SaveOutcome
}

/** Un archivo compartido (vídeo o foto), ya copiado a la carpeta de la que MediaDownloader acepta `file:`. */
data class SharedFile(val file: File, val type: MediaType)

/** Lo que pasa al compartir: guardar el post al instante como PENDING y encargar la extracción. */
class SaveRepository(
    private val postDao: PostDao,
    private val workManager: WorkManager,
    private val now: () -> Long = System::currentTimeMillis,
    private val mediaDownloader: () -> MediaDownloader? = { null },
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

    /** Detiene un guardado en curso. Queda FALLIDO «en pausa», con el enlace, listo para Reintentar. */
    suspend fun pause(postId: Long) {
        workManager.cancelUniqueWork(ExtractWorker.workName(postId))
        postDao.setStatus(postId, SaveStatus.FAILED, REASON_PAUSED)
    }

    /**
     * Posts «guardando» sin trabajo vivo en WorkManager (el worker murió con un Error, o la app se actualizó a mitad):
     * pasan a FALLIDO «interrumpido» para poder reintentarlos. Solo los guardados antes de [startedAt], para no
     * pisar uno que se está compartiendo justo ahora.
     * ponytail: un retry pulsado en el mismo milisegundo del arranque podría marcarse; no compensa un candado.
     */
    suspend fun recoverStuck(startedAt: Long) = withContext(Dispatchers.IO) {
        postDao.clearErrorTitles()
        postDao.clearErrorTexts()
        for (id in postDao.pendingIdsSavedBefore(startedAt)) {
            val alive = workManager.getWorkInfosForUniqueWork(ExtractWorker.workName(id)).get().any { !it.state.isFinished }
            if (!alive) postDao.setStatus(id, SaveStatus.FAILED, REASON_INTERRUPTED)
        }
    }

    /**
     * Vídeos o fotos compartidos como archivo (una historia bajada con otra app, algo de la galería). Son la copia:
     * no hay nada que extraer. Con enlace, el post es el de ese enlace (y si estaba PARCIAL, queda completo);
     * sin enlace, es un post [Network.LOCAL] identificado por el hash del primer archivo, así no se duplica.
     */
    suspend fun saveFiles(sharedText: String, files: List<SharedFile>): SaveOutcome {
        if (files.isEmpty()) return save(sharedText)
        val downloader = mediaDownloader() ?: return SaveOutcome.NoUrl
        val shared = UrlNormalizer.firstUrl(sharedText)
        val url = shared?.let(UrlNormalizer::canonicalize) ?: "local:${sha256(files.first().file)}"
        val existing = postDao.findByUrl(url)
        if (existing?.status == SaveStatus.OK) {
            files.forEach { it.file.delete() }
            return SaveOutcome.AlreadySaved(existing.id)
        }
        val network = existing?.network ?: if (shared == null) Network.LOCAL else Network.fromCanonicalUrl(url)
        val id = existing?.id ?: postDao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = shared ?: url, network = network, title = null,
                text = (if (shared == null) sharedText else sharedText.replace(shared, "")).trim().ifEmpty { null },
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
                savedAt = now(), status = SaveStatus.PENDING, failureReason = null, categoryId = null,
            ),
        )
        val downloaded = downloader.download(id, network, files.map { ExtractedMedia(it.type, it.file.toURI().toString()) })
        files.forEach { it.file.delete() } // los que no se movieron (demasiado grandes)
        postDao.replaceMedia(id, downloaded.media)
        // ponytail: un archivo que no entra (más de 50 MB) deja el post PARCIAL sin motivo escrito; añadirlo si confunde.
        postDao.setStatus(id, if (downloaded.failedCount == 0) SaveStatus.OK else SaveStatus.PARTIAL, null)
        return SaveOutcome.Enqueued(id)
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Motivos de fallo que pone la app (no un extractor); la UI los traduce. */
const val REASON_PAUSED = "feedvault:paused"
const val REASON_INTERRUPTED = "feedvault:interrupted"
