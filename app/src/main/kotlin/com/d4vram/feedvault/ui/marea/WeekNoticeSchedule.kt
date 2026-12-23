package com.d4vram.feedvault.ui.marea

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.Resources
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.WeekNotice
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Aviso del resumen semanal (D-078): opcional, apagado por defecto, un día y hora a la semana.
 * Mismo esquema que el recordatorio diario: trabajo periódico de 7 días que arranca en el próximo día y hora elegidos.
 * ponytail: WorkManager puede retrasarlo unos minutos, como el recordatorio diario.
 */
object WeekNoticeSchedule {
    private const val WORK = "week-notice"

    /** Cuánto falta hasta el próximo [day] a [minuteOfDay] (si es hoy y ya pasó, dentro de una semana). */
    fun initialDelay(now: ZonedDateTime, day: DayOfWeek, minuteOfDay: Int): Duration {
        var next = now.toLocalDate().with(TemporalAdjusters.nextOrSame(day)).atStartOfDay(now.zone).plusMinutes(minuteOfDay.toLong())
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        return Duration.between(now, next)
    }

    fun apply(context: Context, notice: WeekNotice, now: ZonedDateTime = ZonedDateTime.now()) {
        val work = WorkManager.getInstance(context)
        if (!notice.enabled) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<WeekNoticeWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(initialDelay(now, notice.day, notice.minuteOfDay).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        // Como el recordatorio: el día u hora nuevos solo se aplican a un trabajo nuevo.
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    /** «Guardaste 12 posts · volviste a abrir 9 · subrayaste 6 frases»: lo mismo en la tarjeta y en el aviso. Sin ceros. */
    fun line(res: Resources, s: WeekSummary): String = listOfNotNull(
        s.saved.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.week_saved, it, it) },
        s.reopened.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.week_reopened, it, it) },
        s.highlights.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.week_highlights, it, it) },
        s.rescued.size.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.week_rescued, it, it) },
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }
        // Semana sin nada propio pero con algo de hace un año: que el texto no salga vacío.
        .ifEmpty { res.getString(R.string.week_year_ago) }

    class WeekNoticeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val container = (applicationContext as FeedVaultApp).container
            if (!container.settings.weekNotice.value.enabled || !MareaReminder.canNotify(applicationContext)) return Result.success()
            val now = ZonedDateTime.now()
            val summary = WeekSummary.load(
                container.postDao, container.highlightDao, container.settings, now.toLocalDate(), now.zone,
                WeekFields.of(Locale.getDefault()).firstDayOfWeek,
            )
            // Semana vacía (nada guardado, abierto ni subrayado): no se molesta.
            if (summary.isEmpty) return Result.success()
            notify(applicationContext, line(applicationContext.resources, summary))
            return Result.success()
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // comprobado en canNotify()
    private fun notify(context: Context, text: String) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(MareaReminder.CHANNEL, context.getString(R.string.nav_marea), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(context, 3, MainActivity.openWeek(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, MareaReminder.CHANNEL)
            .setSmallIcon(R.drawable.ic_waves)
            .setContentTitle(context.getString(R.string.week_notice_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(5, notification) // 1 Marea, 2 Rescatado y regenerar, 3–4 compresión, 6 copia de seguridad
    }
}
