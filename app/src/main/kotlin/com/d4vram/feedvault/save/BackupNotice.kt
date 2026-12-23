package com.d4vram.feedvault.save

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.marea.MareaReminder

/**
 * Notificación «Haciendo copia de seguridad · 43 %» mientras se escribe una copia (automática, «Hacer copia ahora»
 * o «Exportar copia»). En Android 16+ es una «Live Update»: barra de progreso y chip con el % en la barra de estado.
 * Es una notificación normal, no un servicio en primer plano: se puede mostrar también desde segundo plano (D-089).
 */
object BackupNotice {
    private const val CHANNEL = "backup"
    private const val NOTIFICATION_ID = 6 // 1 Marea, 2 Rescatado y regenerar, 3–4 compresión, 5 «Tu semana»

    fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)

    /**
     * Corre [block] con la notificación al día; se quita al acabar, falle o no. Se repinta solo al cambiar el % y
     * como mucho una vez por segundo: Android descarta las actualizaciones si llegan más de 5 por segundo («Shedding notify»).
     */
    suspend fun <T> track(
        context: Context,
        @StringRes title: Int = R.string.backup_notice_title, // «Exportar copia» pasa el suyo
        block: suspend (onProgress: (Long, Long) -> Unit) -> T,
    ): T {
        var last = 0
        var lastAt = SystemClock.elapsedRealtime()
        show(context, title, 0)
        try {
            return block { done, total ->
                val p = percent(done, total)
                val now = SystemClock.elapsedRealtime()
                if (p != last && now - lastAt >= 1_000) {
                    last = p
                    lastAt = now
                    show(context, title, p)
                }
            }
        } finally {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // comprobado con canNotify()
    private fun show(context: Context, @StringRes title: Int, percent: Int) {
        if (!MareaReminder.canNotify(context)) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.backup_notice_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val text = context.getString(R.string.backup_notice_percent, percent)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_upload)
            .setContentTitle(context.getString(title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(true) // Android 16+: Live Update, con chip en la barra de estado
            .setShortCriticalText(text)      // lo que pone el chip
            .setStyle(NotificationCompat.ProgressStyle().setProgress(percent).setStyledByProgress(true))
        // ProgressStyle solo se dibuja en Android 16+ (API 36); antes, la barra clásica.
        if (Build.VERSION.SDK_INT < 36) builder.setProgress(100, percent, false)
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
    }
}
