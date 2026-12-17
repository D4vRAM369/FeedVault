package com.d4vram.feedvault.save

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.marea.MareaReminder
import java.util.concurrent.TimeUnit

/**
 * Repaso semanal de Rescatado (D-074): opcional y apagado por defecto, porque pregunta a cada red por los posts
 * guardados. Solo con wifi y cargando. Si encuentra rescatados nuevos, avisa.
 */
object RescueSchedule {
    private const val WORK = "rescue-weekly"
    private const val CHANNEL = "rescued"

    fun apply(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK)
            return
        }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
        val request = PeriodicWorkRequestBuilder<RescueWorker>(7, TimeUnit.DAYS).setConstraints(constraints).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request) // KEEP: no reinicia la semana
    }

    class RescueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val container = (applicationContext as FeedVaultApp).container
            if (!container.settings.rescue.value.weekly) return Result.success()
            val found = container.rescue.weekly()
            if (found > 0 && MareaReminder.canNotify(applicationContext)) notify(applicationContext, found)
            return Result.success()
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // comprobado en canNotify()
    private fun notify(context: Context, count: Int) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.rescue_title), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 2, MainActivity.openRescued(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_history)
            .setContentTitle(context.resources.getQuantityString(R.plurals.rescue_notice_title, count, count))
            .setContentText(context.getString(R.string.rescue_notice_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(2, notification)
    }
}
