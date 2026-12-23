package com.d4vram.feedvault.save

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.d4vram.feedvault.AutoBackupSettings
import com.d4vram.feedvault.FeedVaultApp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Copia automática (.zip, como «Exportar copia») a una carpeta que el usuario eligió con SAF.
 * Rotación: se escribe la nueva y, SOLO si salió bien, se borran las más viejas hasta dejar [AutoBackupSettings.keep].
 * Se escribe como [PART_PREFIX] y se renombra al acabar: si el sistema mata el proceso a mitad, el resto no cuenta como copia.
 * Solo se tocan archivos con el prefijo [PREFIX]: nada que el usuario tenga en esa carpeta corre peligro.
 * ponytail: sin cifrar. Cifrarla pediría guardar la contraseña en el móvil (Keystore); añadir si hace falta.
 */
object AutoBackup {
    private const val WORK = "auto-backup"
    private const val WORK_NOW = "auto-backup-now"
    const val PREFIX = "FeedVault-auto-"
    private const val PART_PREFIX = "FeedVault-part-"
    private const val MIME = "application/zip"
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

    /** Una copia cada vez: la periódica y «Copiar ahora» no pueden pisarse la rotación. */
    private val lock = Mutex()

    /** Nombre con fecha que ordena bien como texto: el orden alfabético es el cronológico. */
    fun fileName(at: LocalDateTime): String = "$PREFIX${stamp.format(at)}.zip"

    /** Nombre mientras se escribe; [toDelete] borra los que se quedaron a medias. */
    fun partName(at: LocalDateTime): String = "$PART_PREFIX${stamp.format(at)}.zip"

    /** Qué borrar tras guardar una copia nueva: las automáticas más viejas que sobran y las que quedaron a medias. Lo demás no se toca. */
    fun toDelete(names: List<String>, keep: Int): List<String> =
        names.filter { it.startsWith(PREFIX) && it.endsWith(".zip") }.sortedDescending().drop(keep.coerceAtLeast(1)) +
            names.filter { it.startsWith(PART_PREFIX) && it.endsWith(".zip") }

    /**
     * Programa (o quita) la copia periódica. UPDATE: cambiar el intervalo no reinicia la cuenta ni lanza una copia ya.
     * Al encenderla por primera vez, la primera copia sale enseguida.
     */
    fun schedule(context: Context, settings: AutoBackupSettings) {
        val work = WorkManager.getInstance(context)
        if (!settings.enabled || settings.folder == null) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<Worker>(settings.intervalHours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** «Hacer copia ahora», sin condiciones de batería. */
    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<Worker>().build())
    }

    fun nowFlow(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NOW)

    /** Escribe la copia en [tree] y rota. Si falla a medias, borra el archivo incompleto y deja las viejas intactas. */
    suspend fun write(
        resolver: ContentResolver, tree: Uri, keep: Int, backup: Backup, at: LocalDateTime,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = twice { DocumentsContract.createDocument(resolver, parent, MIME, partName(at)) ?: throw BackupException("Cannot create file") }
        try {
            resolver.openOutputStream(doc, "w")?.use { backup.export(it, onProgress) } ?: throw BackupException("Cannot open file")
            twice { DocumentsContract.renameDocument(resolver, doc, fileName(at)) }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
        val children = list(resolver, tree)
        // Android 8-9 no avisa si el renombrado falla: sin la copia con su nombre final, no se rota nada.
        if (fileName(at) !in children) throw BackupException("Cannot rename file")
        toDelete(children.keys.toList(), keep).forEach { name ->
            children[name]?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }

    /**
     * En segundo plano el proveedor de la carpeta suele estar congelado: al llamarle, el sistema lo mata
     * («Sync transaction while frozen») y createDocument/renameDocument revientan con un NPE. El segundo intento arranca uno nuevo.
     */
    private inline fun <T> twice(block: () -> T): T = runCatching(block).getOrElse { block() }

    /** Nombre → URI de cada archivo de la carpeta. */
    private fun list(resolver: ContentResolver, tree: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return buildMap {
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) put(c.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
            }
        }
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val container = (applicationContext as FeedVaultApp).container
            val current = container.settings.autoBackup.value
            val folder = current.folder ?: return Result.success()
            // Sin reintentos: si falla (carpeta borrada, permiso retirado, sin espacio) se ve en Ajustes y se prueba en la siguiente.
            val error = lock.withLock {
                runCatching {
                    BackupNotice.track(applicationContext) { progress ->
                        write(applicationContext.contentResolver, folder.toUri(), current.keep, container.backup, LocalDateTime.now(), progress)
                    }
                }
                    .exceptionOrNull()
            }
            val latest = container.settings.autoBackup.value
            container.settings.setAutoBackup(
                if (error == null) latest.copy(lastAt = System.currentTimeMillis(), lastError = null)
                else latest.copy(lastError = error.message ?: error.javaClass.simpleName),
            )
            return Result.success()
        }
    }
}
