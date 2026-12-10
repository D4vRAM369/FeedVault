package com.d4vram.feedvault.save

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.marea.MareaReminder

/**
 * Un eslabón de la cadena «compress»: recomprime a HEVC los vídeos de un post. Va en primer plano (dataSync):
 * WorkManager corta a los 10 min un trabajo normal y lo repetiría desde cero, en bucle con un vídeo largo.
 * Un post borrado o a medio guardar se salta con success: un failure cortaría el resto de la cadena.
 */
class CompressWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as FeedVaultApp).container
        val post = container.postDao.getById(inputData.getLong(Compress.KEY_POST_ID, -1))
        // Lo liberado por los eslabones anteriores llega como entrada (WorkManager pasa la salida al siguiente).
        // El primer eslabón de cada tanda empieza de 0: con APPEND hereda la salida de la tanda anterior ya terminada.
        var freed = if (inputData.getBoolean(Compress.KEY_FIRST, false)) 0 else inputData.getLong(Compress.KEY_FREED, 0)
        val index = inputData.getInt(Compress.KEY_INDEX, 1)
        val total = inputData.getInt(Compress.KEY_TOTAL, 1)
        if (post != null && post.status != SaveStatus.PENDING) {
            report(post.id, index, total, 0f)
            val videos = container.postDao.mediaFor(post.id)
                .filter { it.type == MediaType.VIDEO }
                .mapNotNull { m -> m.localPath?.let(container.mediaDownloader::file) }
                .filter(container.videoCompressor::isCompressible)
            videos.forEachIndexed { i, file ->
                // Un archivo raro (o un fallo síncrono de Transformer) no tumba el resto de la cadena.
                freed += try {
                    container.videoCompressor.compress(file) { f -> report(post.id, index, total, CompressionMath.postFraction(i, videos.size, f)) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    0L
                }
            }
        }
        if (index >= total) Compress.showDone(applicationContext, freed)
        return Result.success(workDataOf(Compress.KEY_FREED to freed))
    }

    private var lastPercent = -1

    /**
     * «Comprimiendo 2 de 5 · 43 %»: en la notificación (setForeground la actualiza sin pedir permiso) y en
     * WorkInfo.progress, que lee la pantalla. Solo al cambiar de 1 %, para no escribir en la BD de WorkManager cada vez.
     */
    private suspend fun report(postId: Long, index: Int, total: Int, postFraction: Float) {
        val percent = (postFraction * 100).toInt()
        if (percent == lastPercent) return
        lastPercent = percent
        setProgress(workDataOf(Compress.KEY_POST_ID to postId, Compress.KEY_INDEX to index, Compress.KEY_TOTAL to total, Compress.KEY_PERCENT to percent))
        Compress.tryForeground { setForeground(foregroundInfo(index, total, percent)) }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(inputData.getInt(Compress.KEY_INDEX, 1), inputData.getInt(Compress.KEY_TOTAL, 1), 0)

    private fun foregroundInfo(index: Int, total: Int, percent: Int): ForegroundInfo {
        val notification = Compress.progress(applicationContext, index, total, percent, id)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(Compress.NOTIFICATION_ID, notification, Compress.serviceType(Build.VERSION.SDK_INT))
        } else {
            ForegroundInfo(Compress.NOTIFICATION_ID, notification)
        }
    }
}

/** La cadena de compresión, como [BulkRegenerate]: de uno en uno, con notificación y Cancelar. */
object Compress {
    const val WORK_NAME = "compress"
    const val KEY_POST_ID = "post_id"
    const val KEY_INDEX = "index"
    const val KEY_TOTAL = "total"
    const val KEY_FREED = "freed"
    const val KEY_PERCENT = "percent"
    const val KEY_FIRST = "first"
    const val NOTIFICATION_ID = 3
    private const val DONE_ID = 4
    private const val CHANNEL = "compress"

    /** Tras guardar: solo si el usuario lo activó, el móvil sabe HEVC y el post quedó con algún vídeo en el móvil. */
    fun shouldCompressAfterSave(onSave: Boolean, hevcSupported: Boolean, status: SaveStatus, hasLocalVideo: Boolean) =
        onSave && hevcSupported && hasLocalVideo && (status == SaveStatus.OK || status == SaveStatus.PARTIAL)

    /** APPEND_OR_REPLACE: lo que llega mientras otra tanda corre (un guardado nuevo) se pone a la cola, no la corta. */
    fun enqueue(workManager: WorkManager, postIds: List<Long>) {
        if (postIds.isEmpty()) return
        val requests = postIds.mapIndexed { i, id ->
            OneTimeWorkRequestBuilder<CompressWorker>()
                .setInputData(workDataOf(KEY_POST_ID to id, KEY_INDEX to i + 1, KEY_TOTAL to postIds.size, KEY_FIRST to (i == 0)))
                .build()
        }
        var chain = workManager.beginUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, requests.first())
        requests.drop(1).forEach { chain = chain.then(it) }
        chain.enqueue()
    }

    /**
     * Android 12+ no deja arrancar un servicio en primer plano desde segundo plano (comprimir al guardar con la hoja
     * ya cerrada). Entonces sigue como trabajo normal: casi todos los vídeos de redes tardan menos de 10 min.
     */
    suspend fun tryForeground(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: IllegalStateException) {
        false
    }

    /** Android 15+ tiene un tipo propio para recodificar medios; antes, dataSync. */
    fun serviceType(sdk: Int): Int =
        if (sdk >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC

    fun cancel(workManager: WorkManager, context: Context) {
        workManager.cancelUniqueWork(WORK_NAME)
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun channel(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.compress_channel), NotificationManager.IMPORTANCE_LOW),
    )

    /** «Comprimiendo 3 de 12 · 43 %», con Cancelar: cancelar el eslabón en curso cancela también los siguientes. */
    fun progress(context: Context, index: Int, total: Int, percent: Int, workId: java.util.UUID): Notification {
        channel(context)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_movie)
            .setContentTitle(context.getString(R.string.compress_progress, index, total, percent))
            .setProgress(100, percent, false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.action_cancel), WorkManager.getInstance(context).createCancelPendingIntent(workId))
            .build()
    }

    @android.annotation.SuppressLint("MissingPermission") // comprobado con canNotify()
    fun showDone(context: Context, freed: Long) {
        if (!MareaReminder.canNotify(context)) return
        channel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_movie)
            .setContentTitle(context.getString(R.string.compress_done, formatBytes(context, freed)))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(DONE_ID, notification)
    }
}
