package com.d4vram.feedvault.translate

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.d4vram.feedvault.FeedVaultApp

/**
 * Baja de Mozilla los pares que falten (salta los ya instalados) y publica el progreso en bytes, que leen
 * el aviso de la raíz de la UI y el lector. Un fallo de red se reintenta (WorkManager, con espera creciente);
 * un par que ya no está en el catálogo, o un hash que no cuadra tres veces, termina en failure.
 * ponytail: sin servicio en primer plano; ~24–48 MB caben de sobra en los 10 min de un worker normal.
 * Si se corta, empieza de cero el par a medias (los ya terminados no se repiten).
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val translation = (applicationContext as FeedVaultApp).container.translation
        val store = translation.store
        val keys = inputData.getStringArray(KEY_PAIRS).orEmpty()
        // Con otra clave que la entrada: si alguna vez se encadenan trabajos, WorkManager mete la salida de uno
        // en la entrada del siguiente y la pisaría (error #58).
        val output = workDataOf(KEY_RESULT_PAIRS to keys)
        val catalog = store.catalog() ?: return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure(output)
        val entries = keys.mapNotNull(LangPair::parse)
            .map { catalog[it] ?: return Result.failure(output) }
            .filter(store::needsDownload) // instalado y al día: nada que hacer
        val total = entries.sumOf { it.downloadBytes }
        var before = 0L
        var lastPercent = -1
        suspend fun report(done: Long) {
            val percent = if (total > 0) (done * 100 / total).toInt() else 0
            if (percent == lastPercent) return // solo al cambiar de 1 %: cada setProgress escribe en la BD de WorkManager
            lastPercent = percent
            setProgress(workDataOf(KEY_PAIRS to keys, KEY_DONE to done, KEY_TOTAL to total))
        }
        report(0)
        return try {
            for (entry in entries) {
                store.download(entry) { report(before + it) }
                before += entry.downloadBytes
            }
            Result.success(output)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("FeedVaultTranslate", "Model download failed (attempt $runAttemptCount): $e", e)
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure(output)
        }
    }

    companion object {
        const val KEY_PAIRS = "pairs"
        const val KEY_RESULT_PAIRS = "result_pairs"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        private const val MAX_ATTEMPTS = 3
    }
}
