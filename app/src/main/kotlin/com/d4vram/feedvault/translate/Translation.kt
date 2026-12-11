package com.d4vram.feedvault.translate

import android.content.res.Resources
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** Descarga en curso: [done] de [total] bytes de los pares [pairs]. */
data class DownloadProgress(val pairs: List<LangPair>, val done: Long, val total: Long) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Traducción en el dispositivo (D-050): todo pasa en el móvil; a la red solo sale la descarga de modelos
 * desde Mozilla. Lo usan el lector, Ajustes y la raíz de la UI (descarga automática y su aviso).
 */
class Translation(val store: ModelStore, private val workManager: WorkManager) {

    /** Idiomas con modelo (en las dos direcciones con inglés, más el inglés). null sin catálogo. */
    suspend fun languages(): Set<String>? = store.catalog()?.keys?.flatMap { listOf(it.from, it.to) }?.toSet()

    /**
     * Idioma del móvil (el del sistema, no el de FeedVault: la app solo está en inglés y español) al que
     * traducir: el primero de la lista de idiomas de Android que tenga modelo.
     */
    suspend fun deviceTarget(): String? = languages()?.let { Languages.target(deviceLocales(), it) }

    private fun deviceLocales(): List<Locale> = Resources.getSystem().configuration.locales.let { l -> (0 until l.size()).map(l::get) }

    /** Pares necesarios para [from] → [to] según el catálogo; null si no hay modelo para ese camino. */
    suspend fun route(from: String, to: String): List<LangPair>? {
        val catalog = store.catalog() ?: return null
        return Languages.route(from, to) { it in catalog }
    }

    /** Bytes por descargar de los pares que faltan. */
    suspend fun missingBytes(pairs: List<LangPair>): Long {
        val catalog = store.catalog() ?: return 0
        return pairs.filter { it !in store.installed.value }.sumOf { catalog[it]?.downloadBytes ?: 0 }
    }

    /**
     * Encola la descarga. [automatic] (la del idioma del móvil al abrir la app): solo con Wi-Fi u otra red
     * sin límite de datos, para no gastar ~24 MB de datos móviles sin que el usuario lo pida.
     */
    fun download(pairs: List<LangPair>, automatic: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_PAIRS to pairs.map { it.key }.toTypedArray()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (automatic) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .addTag(WORK_TAG)
            .build()
        // APPEND_OR_REPLACE: de una en una (cada par se baja una sola vez: el worker salta los instalados).
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * Al abrir la app: si el idioma del móvil no es el inglés y falta su modelo inglés → idioma del móvil,
     * se baja solo. Es el que usa cualquier traducción a ese idioma (directa o pasando por inglés).
     */
    suspend fun ensureDeviceModel() {
        val target = deviceTarget() ?: return
        if (target == PIVOT) return // al inglés: cada idioma de origen necesita el suyo; se baja al traducir
        val pair = LangPair(PIVOT, target)
        // Ya pedida (esperando al Wi-Fi o en marcha): no se encola otra en cada arranque.
        if (pair in store.installed.value || downloads.first().any { !it.state.isFinished }) return
        download(listOf(pair), automatic = true)
    }

    /** Descargas de modelos: la que está en marcha con su progreso, y su estado (para avisar al terminar). */
    val downloads: Flow<List<WorkInfo>> = workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME)

    fun progressOf(info: WorkInfo): DownloadProgress = DownloadProgress(
        // Durante la descarga, en el progreso; al terminar, en la salida del worker.
        pairs = (info.progress.getStringArray(ModelDownloadWorker.KEY_PAIRS) ?: info.outputData.getStringArray(ModelDownloadWorker.KEY_RESULT_PAIRS))
            .orEmpty().mapNotNull(LangPair::parse),
        done = info.progress.getLong(ModelDownloadWorker.KEY_DONE, 0),
        total = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL, 0),
    )

    val running: Flow<DownloadProgress?> = downloads.map { list ->
        list.firstOrNull { it.state == WorkInfo.State.RUNNING }?.let(::progressOf)
    }

    // ---- Motor ----

    private val engine = Mutex()
    /** Modelos cargados (mmap, ~30 MB de memoria virtual cada uno). Como mucho [MAX_LOADED]. */
    private val loaded = LinkedHashMap<LangPair, Long>()

    /**
     * Traduce el Markdown de un post por [route] (uno o dos pares, ya instalados) y devuelve Markdown con la
     * misma estructura. Las llamadas van de una en una.
     */
    suspend fun translate(markdown: String, route: List<LangPair>): String = withContext(Dispatchers.Default) {
        val texts = MarkdownSegments.texts(markdown)
        if (texts.isEmpty() || route.isEmpty()) return@withContext markdown
        engine.withLock {
            val handles = route.map(::model).toLongArray()
            MarkdownSegments.rebuild(markdown, BergamotNative.translate(handles, texts.toTypedArray()).toList())
        }
    }

    /** Borra un par del móvil (soltándolo antes del motor si estaba cargado). */
    suspend fun delete(pair: LangPair) {
        engine.withLock { loaded.remove(pair)?.let(BergamotNative::freeModel) }
        withContext(Dispatchers.IO) { store.delete(pair) }
    }

    private fun model(pair: LangPair): Long {
        loaded.remove(pair)?.let { loaded[pair] = it; return it } // al final: el más reciente
        val files = store.files(pair)
        val model = files["model"] ?: error("Model $pair is not installed")
        val handle = BergamotNative.loadModel(
            model = model.path,
            vocabulary = (files["vocab"] ?: files.getValue("srcvocab")).path,
            targetVocabulary = files["trgvocab"]?.path,
            shortlist = files.getValue("lex").path,
        )
        loaded[pair] = handle
        while (loaded.size > MAX_LOADED) loaded.remove(loaded.keys.first())?.let(BergamotNative::freeModel)
        return handle
    }

    companion object {
        const val WORK_NAME = "translation-models"
        const val WORK_TAG = "translation"
        private const val MAX_LOADED = 3
    }
}
