package com.d4vram.feedvault.save

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.work.ExistingWorkPolicy
import androidx.work.await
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
    /** Adónde lleva un enlace corto; null si no se sabe (sin red, enlace caducado) y se guarda tal cual. */
    private val resolveShortLink: suspend (String) -> String? = { null },
) {
    suspend fun save(sharedText: String): SaveOutcome {
        val shared = UrlNormalizer.firstUrl(sharedText) ?: return SaveOutcome.NoUrl
        val url = canonicalUrl(shared) ?: return SaveOutcome.NoUrl
        postDao.findByUrl(url)?.let { existing ->
            if (existing.trashedAt != null) postDao.restore(existing.id)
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
                // Quora: lo compartido lleva ?srid=… (quién lo pasó) y la ruta ya basta para abrirlo: se guarda la limpia.
                // ponytail: solo Quora; el resto guarda lo compartido (enlaces cortos, parámetros que sí importan).
                canonicalUrl = url, originalUrl = if (Network.fromCanonicalUrl(url) == Network.QUORA && url.toHttpUrlOrNull()?.host?.endsWith("quora.com") == true) url else shared,
                network = Network.fromCanonicalUrl(url), title = null, text = null,
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
                savedAt = now(), status = SaveStatus.PENDING, failureReason = null, categoryId = null,
            ),
        )
        ExtractWorker.enqueue(workManager, id, ExistingWorkPolicy.KEEP)
        return SaveOutcome.Enqueued(id)
    }

    /**
     * La URL que identifica al post. Un enlace corto se sigue antes de buscar duplicados: si no, compartir de nuevo un
     * post a medias creaba otro, y ExtractWorker lo borraba por repetido mientras la captura lo estaba completando.
     */
    private suspend fun canonicalUrl(shared: String): String? {
        val url = UrlNormalizer.canonicalize(shared) ?: return null
        if (!UrlNormalizer.isShortLink(url)) return url
        return resolveShortLink(shared)?.let(UrlNormalizer::canonicalize) ?: url
    }

    suspend fun retry(postId: Long) {
        postDao.setStatus(postId, SaveStatus.PENDING, null)
        ExtractWorker.enqueue(workManager, postId, ExistingWorkPolicy.REPLACE)
    }

    /**
     * «Regenerar medios» desde el lector: vuelve a extraer sin pasar por PENDIENTE (el post se sigue viendo) y sin
     * estropear lo guardado si falla. Solo baja los medios que falten; el texto se pone al día. El resultado
     * (RegenReport) sale del trabajo `extract-<id>`, que el lector observa. Espera a que el trabajo quede encolado.
     */
    suspend fun regenerate(postId: Long) {
        ExtractWorker.enqueue(workManager, postId, ExistingWorkPolicy.REPLACE, regenerate = true).await()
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
        val url = shared?.let { canonicalUrl(it) } ?: "local:${sha256(files.first().file)}"
        val existing = postDao.findByUrl(url)
        if (existing?.trashedAt != null) postDao.restore(existing.id)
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
        // ponytail: un archivo que no entra (más de MAX_MEDIA_MB) deja el post PARCIAL sin motivo escrito; añadirlo si confunde.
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
/** Post que llegó en un .json/.csv: tiene texto y datos, pero aún no sus fotos ni vídeos. */
const val REASON_IMPORTED = "feedvault:imported"
/** Sin texto ni medios (muro de login, página vacía): pedirlo otra vez da lo mismo. */
const val REASON_EMPTY_PAGE = "feedvault:empty-page"
/** Reto anti-bots (Cloudflare, Vercel): pide un navegador de verdad; reintentar desde FeedVault da lo mismo. */
const val REASON_ANTIBOT = "feedvault:antibot"
/** Red caída, sin DNS, timeout: el detalle técnico no le dice nada a quien lo lee. */
const val REASON_NETWORK = "feedvault:network"

/**
 * Qué significa un motivo de fallo para quien usa la app. [dead]: con esta versión no se podrá guardar, reintentar
 * no cambia nada. [fixable]: un cambio en FeedVault lo arreglaría, así que merece un Issue. Un post borrado o privado
 * no tiene arreglo; que la red rechace la forma de pedir de FeedVault (un 400) o un fallo raro, sí.
 */
enum class FailureKind(val dead: Boolean, val fixable: Boolean) {
    PAUSED(false, false), INTERRUPTED(false, false), IMPORTED(false, false), TEMPORARY(false, false),
    GONE(true, false), PRIVATE(true, false), EMPTY_PAGE(true, false), ANTIBOT(true, false),
    REJECTED(true, true), UNKNOWN(false, true);

    companion object {
        private val GONE_RE = Regex("""\bHTTP 4(04|10)\b""")
        private val PRIVATE_RE = Regex("""\bHTTP 40[13]\b|login required|private|sign in to|log in to""", RegexOption.IGNORE_CASE)
        private val TEMPORARY_RE = Regex(
            """\bHTTP (429|5\d\d)\b|timeout|timed out|unable to resolve host|failed to connect|connection reset""",
            RegexOption.IGNORE_CASE,
        )
        private val CLIENT_RE = Regex("""\bHTTP 4\d\d\b""")

        /** El orden importa: con dos motivos («HTTP 403 · HTTP 503») manda el que no tiene vuelta atrás. */
        fun of(reason: String?): FailureKind? = when {
            reason.isNullOrBlank() -> null
            reason == REASON_PAUSED -> PAUSED
            reason == REASON_INTERRUPTED -> INTERRUPTED
            reason == REASON_IMPORTED -> IMPORTED
            reason == REASON_EMPTY_PAGE -> EMPTY_PAGE
            reason == REASON_ANTIBOT -> ANTIBOT
            reason == REASON_NETWORK -> TEMPORARY
            GONE_RE.containsMatchIn(reason) -> GONE
            PRIVATE_RE.containsMatchIn(reason) -> PRIVATE
            TEMPORARY_RE.containsMatchIn(reason) -> TEMPORARY
            CLIENT_RE.containsMatchIn(reason) -> REJECTED
            else -> UNKNOWN
        }

        /** «HTTP 400», para nombrar el rechazo sin el resto del texto técnico. */
        fun httpCode(reason: String?) = reason?.let { CLIENT_RE.find(it)?.value }
    }
}
