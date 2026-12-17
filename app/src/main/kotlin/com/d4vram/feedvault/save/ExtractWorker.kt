package com.d4vram.feedvault.save

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Extrae un post en segundo plano: texto y medios. WorkManager lo retoma aunque se cierre la app
 * o se vaya la red. Tres intentos; si el último falla, el post queda FAILED pero nunca se pierde.
 */
class ExtractWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val dao = (applicationContext as FeedVaultApp).container.postDao
        // Si el post se borró a mitad de una tanda, success y no failure: un failure cortaría el resto de la cadena.
        val post = dao.getById(inputData.getLong(KEY_POST_ID, -1)) ?: return Result.success()
        // Forzado = «Regenerar medios» en tanda: el post ya está guardado y no se toca hasta tener algo mejor.
        val force = inputData.getBoolean(KEY_FORCE, false)
        // «Regenerar medios» de un post desde el lector: como la tanda (no estropea lo guardado), y además devuelve
        // un RegenReport para el chip del lector.
        val regenerate = inputData.getBoolean(KEY_REGENERATE, false)
        val index = inputData.getInt(BulkRegenerate.KEY_INDEX, 0)
        val total = inputData.getInt(BulkRegenerate.KEY_TOTAL, 0)
        if (force) BulkRegenerate.showProgress(applicationContext, index, total, id)
        SaveProgress.clear(post.id) // un intento anterior pudo dejarla a medias
        try {
            return kotlinx.coroutines.withContext(ProgressTarget(post.id)) { extract(post, force, regenerate) }
        } finally {
            SaveProgress.clear(post.id)
            if (force) BulkRegenerate.finish(applicationContext, index, total)
        }
    }

    private suspend fun extract(post: com.d4vram.feedvault.data.Post, forced: Boolean, regenerate: Boolean): Result {
        val container = (applicationContext as FeedVaultApp).container
        val dao = container.postDao
        val force = forced || regenerate
        // Lo que ya está en disco, por posición: no se vuelve a bajar (Regenerar solo recupera lo que falta).
        val kept = dao.mediaFor(post.id).mapNotNull { m -> m.localPath?.let { m.position to (m.type to it) } }.toMap()
        fun done(report: RegenReport) = if (regenerate) Result.success(report.toData()) else Result.success()
        // Ya completo por otra vía (captura asistida de Reddit): no se pisa con una extracción peor.
        if (post.status == SaveStatus.OK && !force) return Result.success()

        return try {
            val extracted = container.registry.extract(post.originalUrl)
            val p = extracted.post
            // Enlace corto (reddit.com/r/…/s/…, pin.it): la URL real del post se conoce ahora, tras las redirecciones.
            p.resolvedUrl?.takeIf { UrlNormalizer.isShortLink(post.canonicalUrl) }
                ?.let(UrlNormalizer::canonicalize)?.takeIf { it != post.canonicalUrl }
                ?.let { resolved ->
                    if (dao.findByUrl(resolved) != null) {
                        // Ya estaba guardado con otro enlace corto: este es un duplicado recién creado.
                        // ponytail: se borra sin mirar si el usuario lo tocó en estos segundos; fusionar si llega a pasar.
                        dao.delete(post)
                        return Result.success()
                    }
                    dao.setCanonicalUrl(post.id, resolved)
                }
            if (!force && dao.getById(post.id)?.status == SaveStatus.OK) return Result.success() // se completó mientras extraíamos
            // En tanda, un post que estaba bien no se cambia por lo que saque el extractor genérico (suele ser peor).
            if (force && post.status == SaveStatus.OK && extracted.usedFallback) return done(RegenReport(kept = kept.size))
            if (extracted.bySpecific && p.network != post.network) dao.setNetwork(post.id, p.network)
            val previous = dao.mediaFor(post.id).mapNotNull { m -> m.localPath?.let { m.sourceUrl to it } }.toMap()
            val downloaded = container.mediaDownloader.download(post.id, post.network, extracted.post.media, previous, kept)
            dao.replaceMedia(post.id, downloaded.media)
            // Sin texto ni medios (muro de login, página vacía) no es una copia: PARTIAL para poder reintentar.
            // El título solo cuenta si viene del extractor de la red (un enlace de Reddit); del genérico suele ser «Instagram».
            // Texto nuevo (formato y saltos al día), salvo que sea un recorte del guardado (tuit largo ya completado).
            val text = regeneratedText(post.text, com.d4vram.feedvault.extract.UiChrome.strip(p.text))
            val keptLonger = text != null && text == post.text && p.text != null && p.text != post.text
            val empty = text.isNullOrBlank() && downloaded.media.isEmpty() &&
                (!extracted.bySpecific || p.title.isNullOrBlank())
            dao.applyExtraction(
                post.id, p.title, text, p.authorName, p.authorHandle, p.publishedAt,
                // Una red con captura visible y sin extractor propio (Quora): lo del genérico es solo la vista previa.
                flair = p.flair,
                status = if (extracted.usedFallback || downloaded.failedCount > 0 || empty || (!p.complete && !(keptLonger && post.network == Network.X)) || previewOnly(post.network, extracted.bySpecific)) SaveStatus.PARTIAL else SaveStatus.OK,
            )
            // Con motivo, la tanda sabe si vale la pena volver a pedirlo (BulkRegenerate.deadEnd).
            // El antibot manda sobre el motivo del extractor propio: explica por qué tampoco respondió la web.
            val reason = REASON_ANTIBOT.takeIf { empty && p.antibot } ?: extracted.fallbackReason ?: REASON_EMPTY_PAGE.takeIf { empty }
            reason?.let { dao.setStatus(post.id, SaveStatus.PARTIAL, it) }
            dao.countAttempt(post.id, FailureKind.of(reason)?.dead == true)
            compressIfWanted(container, post.id, downloaded.media)
            done(RegenReport(
                textChanged = text != post.text, keptLongerText = keptLonger,
                recovered = downloaded.media.count { it.localPath != null } - downloaded.keptCount,
                kept = downloaded.keptCount, missing = downloaded.failedCount,
            ))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Red caída, 5xx, HTML raro: se reintenta; al tercero se da por perdido. Un 4xx (400 de Facebook a quien no es
            // navegador, 403, 404) no cambia reintentando: falla ya, sin dejar la hoja en «Guardando» un par de minutos.
            if (runAttemptCount < MAX_ATTEMPTS - 1 && !isPermanent(e)) return Result.retry()
            failed(post, force, if (e is java.io.IOException) REASON_NETWORK else e.message ?: e.javaClass.simpleName, regenerate)
        } catch (e: Error) {
            // Una librería que no carga, falta de memoria…: reintentar daría lo mismo. FALLIDO con motivo, no «guardando» eterno.
            failed(post, force, listOfNotNull(e.javaClass.simpleName, e.message).joinToString(": "), regenerate)
        }
    }

    /**
     * Fallo definitivo de este intento. Cuenta para [com.d4vram.feedvault.data.Post.deadFails]. En tanda no estropea lo
     * guardado: el post sigue como estaba, pero si no tiene salida se apunta el motivo, para que la tanda lo sepa.
     */
    private suspend fun failed(post: com.d4vram.feedvault.data.Post, force: Boolean, reason: String, regenerate: Boolean = false): Result {
        val dao = (applicationContext as FeedVaultApp).container.postDao
        val dead = FailureKind.of(reason)?.dead == true
        dao.countAttempt(post.id, dead)
        when {
            !force || post.status == SaveStatus.FAILED -> dao.setStatus(post.id, SaveStatus.FAILED, reason)
            dead -> dao.setFailureReason(post.id, reason)
        }
        return if (regenerate) Result.success(RegenReport(error = reason).toData()) else Result.success()
    }

    /** «Comprimir al guardar» (Ajustes → Compresión): encola el post; el guardado no espera a la compresión. */
    private suspend fun compressIfWanted(container: com.d4vram.feedvault.AppContainer, postId: Long, media: List<com.d4vram.feedvault.data.Media>) {
        val onSave = container.settings.compression.value.onSave
        if (!onSave) return // no consultar encoders si está apagado
        val status = container.postDao.getById(postId)?.status ?: return
        val hasVideo = media.any { it.type == com.d4vram.feedvault.data.MediaType.VIDEO && it.localPath != null }
        if (Compress.shouldCompressAfterSave(onSave, container.videoCompressor.hevcSupported(), status, hasVideo)) {
            Compress.enqueue(container.workManager, listOf(postId))
        }
    }

    companion object {
        const val KEY_POST_ID = "postId"
        const val KEY_FORCE = "force"
        const val KEY_REGENERATE = "regenerate"
        private const val MAX_ATTEMPTS = 3

        fun workName(postId: Long) = "extract-$postId"

        /** «HTTP 4xx» en el motivo (salvo 429, demasiadas peticiones): la red ha dicho que no y lo seguirá diciendo. */
        internal fun isPermanent(e: Exception) = e is com.d4vram.feedvault.extract.ExtractionException && isPermanent(e.message)

        /** Lo mismo leído del motivo guardado en el post. */
        internal fun isPermanent(reason: String?) = PERMANENT.containsMatchIn(reason.orEmpty())

        private val PERMANENT = Regex("""\bHTTP 4(?!29)\d\d\b""")

        /** Quora no se deja leer fuera de un navegador: sin la captura visible, lo guardado es solo la vista previa. */
        internal fun previewOnly(network: com.d4vram.feedvault.model.Network, bySpecific: Boolean) =
            !bySpecific && network == com.d4vram.feedvault.model.Network.QUORA

        fun enqueue(workManager: WorkManager, postId: Long, policy: ExistingWorkPolicy, regenerate: Boolean = false): Operation {
            val request = OneTimeWorkRequestBuilder<ExtractWorker>()
                .setInputData(workDataOf(KEY_POST_ID to postId, KEY_REGENERATE to regenerate))
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            return workManager.enqueueUniqueWork(workName(postId), policy, request)
        }
    }
}
