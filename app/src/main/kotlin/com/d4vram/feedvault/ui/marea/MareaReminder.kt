package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.model.Markdown
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.MediaType
import java.io.File
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Aviso diario de Marea (RF-17): opcional, apagado por defecto, a la hora que elija el usuario.
 * Un trabajo periódico de WorkManager (24 h) que arranca en la próxima hora elegida.
 * ponytail: WorkManager puede retrasarlo unos minutos (ahorro de batería); AlarmManager exacto pediría otro permiso.
 */
object MareaReminder {
    private const val WORK = "marea-reminder"
    const val CHANNEL = "marea"

    /** Cuánto falta desde [now] hasta la próxima [minuteOfDay] (si ya pasó hoy, mañana). */
    fun initialDelay(now: ZonedDateTime, minuteOfDay: Int): Duration {
        var next = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(minuteOfDay.toLong())
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    /** Programa (o reprograma con la hora nueva) el aviso; si está apagado, lo quita. */
    fun apply(context: Context, enabled: Boolean, minuteOfDay: Int, now: ZonedDateTime = ZonedDateTime.now()) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(initialDelay(now, minuteOfDay).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        // CANCEL_AND_REENQUEUE: el retraso inicial nuevo (la hora cambiada) solo se aplica a un trabajo nuevo.
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    fun canNotify(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val container = (applicationContext as FeedVaultApp).container
            val reminder = container.settings.reminder.value
            val now = ZonedDateTime.now()
            // El trabajo corre a diario; los días no elegidos (I) simplemente no avisa.
            if (!reminder.enabled || now.dayOfWeek !in reminder.days || !canNotify(applicationContext)) return Result.success()
            // Sin nada que mostrar (todo archivado o guardado hoy), no se molesta.
            val ids = MareaPicker.pick(container.postDao.observeLibrary().first().map { it.post }, now.toLocalDate(), now.zone, container.settings.mareaConfig.value)
            if (ids.isEmpty()) return Result.success()
            // Primer post de la marea de hoy
            val firstId = ids.first()
            val postOpt = container.postDao.getById(firstId)
            if (postOpt == null) return Result.success()
            // Room guarda rutas relativas: el archivo real se resuelve con mediaFile().
            val cover = container.postDao.mediaFor(firstId)
                .firstOrNull { it.type == MediaType.IMAGE && it.localPath != null }
                ?.let { container.vaultRepository.mediaFile(it.localPath!!) }
            notify(applicationContext, postOpt, cover)
            return Result.success()
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // comprobado en canNotify()
    private fun notify(context: Context, post: com.d4vram.feedvault.data.Post, coverFile: File?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.nav_marea), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0, MainActivity.openMarea(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val excerpt = post.text?.takeIf { it.isNotBlank() }?.let(Markdown::plain) ?: post.title?.takeIf { it.isNotBlank() } ?: post.canonicalUrl
        val author = post.authorName?.takeIf { it.isNotBlank() }
            ?: post.authorHandle?.takeIf { it.isNotBlank() }
            ?: post.canonicalUrl.substringAfter("://").substringBefore('/')

        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_waves)
            .setContentTitle(context.getString(R.string.marea_reminder_title))
            .setContentText(author)
            .setStyle(NotificationCompat.BigTextStyle().bigText(excerpt).setBigContentTitle(author))
            .setContentIntent(open)
            .setAutoCancel(true)

        // Imagen de portada si existe
        val cover = coverFile?.let(::decodeCover)
        cover?.let { bitmap ->
            builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(bitmap).setBigContentTitle(author).bigLargeIcon(null as android.graphics.Bitmap?))
        }

        NotificationManagerCompat.from(context).notify(1, builder.build())
    }

    /**
     * Portada reducida a unos 512 px. Una foto de 12 MP a tamaño real ocupa ~48 MB y puede agotar la memoria del worker.
     * Si el archivo falta o no se puede leer, null: la notificación sale igual, solo con texto.
     */
    private fun decodeCover(file: File): android.graphics.Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
