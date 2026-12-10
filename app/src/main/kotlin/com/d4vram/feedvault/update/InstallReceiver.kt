package com.d4vram.feedvault.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.d4vram.feedvault.FeedVaultApp

/**
 * Resultado de la sesión de [AppUpdater.install]. Solo se declara en el manifest de la build con actualizador
 * (src/fdroidSelfUpdate). Con éxito no hace nada: Android sustituye la app y la cierra.
 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as FeedVaultApp).container.updater
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                // El aviso del sistema («¿Quieres actualizar esta app?»); si falta el permiso de fuentes desconocidas, lo pide antes.
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity) ?: updater?.installFinished(aborted = false)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater?.installFinished(aborted = true)
            else -> updater?.installFinished(aborted = false)
        }
    }
}
