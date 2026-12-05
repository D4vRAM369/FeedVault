package com.d4vram.feedvault.save

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.marea.MareaReminder
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * «Regenerar medios» de muchos posts a la vez. Una cadena de WorkManager: de uno en uno y con una pausa
 * entre posts, para no saturar a ninguna red. Cada eslabón es el ExtractWorker de siempre en modo «forzado»,
 * que no estropea lo que ya hay (si la extracción sale peor o falla, el post se queda como estaba).
 */
object BulkRegenerate {
    const val WORK_NAME = "regenerate-all"
    const val MAX_DEAD_FAILS = 3
    private const val CHANNEL = "regenerate"
    private const val NOTIFICATION_ID = 2
    private const val PAUSE_SECONDS = 5L

    /**
     * Posts a regenerar. Por defecto, los que tienen algo que arreglar: PARCIAL, FALLIDO o algún medio sin
     * archivo en el móvil. [all]: todos. Nunca los LOCAL (no hay enlace) ni los que se están guardando, ni los
     * que solo la captura visible completa ([needsCapture]): el worker sacaría otra vez la vista previa y
     * volverían a salir como arreglables en cada tanda.
     */
    fun candidates(items: List<PostWithMedia>, all: Boolean, fileExists: (String) -> Boolean): List<Long> =
        pending(items, all, fileExists).filterNot { needsCapture(it.post.network) || skipped(it, all) }.map { it.post.id }

    /** Cuántos se quedan fuera porque con esta versión no se pueden guardar: se dice en el diálogo, no se esconden sin más. */
    fun skippedCount(items: List<PostWithMedia>, all: Boolean, fileExists: (String) -> Boolean): Int =
        pending(items, all, fileExists).count { !needsCapture(it.post.network) && skipped(it, all) }

    /** Sin salida: fuera por defecto; con «todos», solo cuando ya ha fallado así [MAX_DEAD_FAILS] veces seguidas. */
    private fun skipped(item: PostWithMedia, all: Boolean) =
        deadEnd(item.post.failureReason) && (!all || item.post.deadFails >= MAX_DEAD_FAILS)

    /** Cuántos de los que habría que arreglar solo se completan abriéndolos y tocando «Regenerar medios» en el lector. */
    fun captureOnly(items: List<PostWithMedia>, all: Boolean, fileExists: (String) -> Boolean): Int =
        pending(items, all, fileExists).count { needsCapture(it.post.network) }

    fun needsCapture(network: Network) = ExtractWorker.previewOnly(network, bySpecific = false)

    private fun pending(items: List<PostWithMedia>, all: Boolean, fileExists: (String) -> Boolean) = items
        .filter { it.post.network != Network.LOCAL && it.post.status != SaveStatus.PENDING }
        .filter { item ->
            all || item.post.status == SaveStatus.PARTIAL || item.post.status == SaveStatus.FAILED ||
                item.media.any { m -> m.localPath?.let(fileExists) != true }
        }

    /**
     * La misma URL dará lo mismo: borrado, privado, página vacía o un 4xx (salvo 429). Fuera de la tanda por defecto,
     * o cada tanda los volvería a pedir para nada. «Reintentar» uno a uno siempre lo intenta.
     */
    internal fun deadEnd(reason: String?) = FailureKind.of(reason)?.dead == true

    fun enqueue(workManager: WorkManager, postIds: List<Long>, wifiOnly: Boolean) {
        if (postIds.isEmpty()) return
        val network = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val requests = postIds.mapIndexed { i, id ->
            OneTimeWorkRequestBuilder<ExtractWorker>()
                .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id, ExtractWorker.KEY_FORCE to true, KEY_INDEX to i + 1, KEY_TOTAL to postIds.size))
                .setConstraints(Constraints(requiredNetworkType = network))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .apply { if (i > 0) setInitialDelay(PAUSE_SECONDS, TimeUnit.SECONDS) } // cortesía con la red
                .build()
        }
        // ponytail: REPLACE corta una tanda anterior a medias; sus posts siguen como estaban.
        var chain = workManager.beginUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, requests.first())
        requests.drop(1).forEach { chain = chain.then(it) }
        chain.enqueue()
    }

    fun cancel(workManager: WorkManager, context: Context) {
        workManager.cancelUniqueWork(WORK_NAME)
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** «Regenerando 3 de 12», con Cancelar: cancelar el eslabón en curso cancela también los siguientes. */
    @android.annotation.SuppressLint("MissingPermission") // comprobado con canNotify()
    fun showProgress(context: Context, index: Int, total: Int, workId: UUID) {
        if (!MareaReminder.canNotify(context)) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.regenerate_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(context.getString(R.string.regenerate_progress, index, total))
            .setProgress(total, index - 1, false)
            .setOnlyAlertOnce(true)
            .setOngoing(index < total)
            .setTimeoutAfter(TimeUnit.MINUTES.toMillis(5)) // si la tanda se cancela entre eslabones, no se queda colgada
            .addAction(0, context.getString(R.string.action_cancel), WorkManager.getInstance(context).createCancelPendingIntent(workId))
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun finish(context: Context, index: Int, total: Int) {
        if (index >= total) NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    const val KEY_INDEX = "index"
    const val KEY_TOTAL = "total"
}
