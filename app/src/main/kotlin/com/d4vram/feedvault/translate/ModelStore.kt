package com.d4vram.feedvault.translate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Modelos de traducción en el móvil: `noBackupFilesDir/translation/<par>/` (se pueden volver a bajar: fuera
 * de las copias de Android y del .fvault). Un par está instalado cuando existe su marca [READY], que solo se
 * escribe tras comprobar los SHA-256 de todos sus archivos: una descarga cortada nunca se usa.
 */
class ModelStore(private val root: File, private val http: OkHttpClient, private val userAgent: String) {
    private val catalogFile get() = File(root, "catalog.json")

    // Vacío al crearse (se crea en el hilo principal): la primera llamada a [catalog], ya en IO, lee el disco.
    private val _installed = MutableStateFlow(emptySet<LangPair>())
    @Volatile private var scanned = false
    /** Pares listos para usar; cambia al terminar una descarga o al borrar. Se lee tras el primer [catalog]. */
    val installed: StateFlow<Set<LangPair>> = _installed

    @Volatile private var catalogCache: Map<LangPair, ModelEntry>? = null

    /**
     * Catálogo de Mozilla. Se baja una vez y se guarda; se refresca cada [CATALOG_MAX_AGE_MS].
     * Sin red se usa el guardado. null si nunca se ha podido bajar.
     */
    suspend fun catalog(): Map<LangPair, ModelEntry>? = withContext(Dispatchers.IO) {
        if (!scanned) { _installed.value = scanInstalled(); scanned = true }
        catalogCache?.takeIf { fresh() }?.let { return@withContext it }
        val json = runCatching { if (fresh()) null else fetch(ModelCatalog.RECORDS_URL) }.getOrNull()
            ?.also { root.mkdirs(); File(root, "catalog.json.part").apply { writeText(it); renameTo(catalogFile) } }
            ?: catalogFile.takeIf { it.exists() }?.readText()
        json?.let { runCatching { ModelCatalog.parse(it) }.getOrNull() }?.also { catalogCache = it }
    }

    private fun fresh() = catalogFile.exists() && System.currentTimeMillis() - catalogFile.lastModified() < CATALOG_MAX_AGE_MS

    private fun fetch(url: String): String = http.newCall(request(url)).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body.string()
    }

    fun dir(pair: LangPair) = File(root, pair.key)

    /** Archivo de cada tipo (model, vocab, lex, srcvocab, trgvocab) de un par instalado. */
    fun files(pair: LangPair): Map<String, File> =
        File(dir(pair), READY).takeIf { it.exists() }?.readLines()?.mapNotNull { line ->
            line.split('\t').takeIf { it.size == 2 }?.let { (type, name) -> type to File(dir(pair), name) }
        }?.toMap().orEmpty()

    /** Bytes que ocupa en el móvil. */
    fun sizeOnDisk(pair: LangPair) = dir(pair).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /**
     * Baja, comprueba y descomprime los archivos de [entry]. [onProgress] recibe bytes descargados del par.
     * Cualquier fallo (red, hash que no cuadra) borra lo a medias y lanza la excepción.
     */
    suspend fun download(entry: ModelEntry, onProgress: suspend (Long) -> Unit) = withContext(Dispatchers.IO) {
        // En una carpeta aparte: al actualizar, la versión instalada sigue funcionando hasta que la nueva está lista.
        val dir = File(root, entry.pair.key + STAGING)
        dir.deleteRecursively()
        dir.mkdirs()
        try {
            var done = 0L
            for (file in entry.files) {
                val zst = File(dir, file.name + ".zst")
                downloadVerified(file.url, zst, file.hash) { done += it; onProgress(done) }
                val part = File(dir, file.name + ".part")
                BergamotNative.decompressZstd(zst.path, part.path)
                zst.delete()
                if (sha256(part) != file.decompressedHash) throw IOException("${file.name}: hash mismatch after decompressing")
                if (!part.renameTo(File(dir, file.name))) throw IOException("${file.name}: rename failed")
            }
            // La marca, lo último: lista tipo → archivo.
            File(dir, VERSION).writeText(entry.version)
            File(dir, READY).writeText(entry.files.joinToString("\n") { "${it.type}\t${it.name}" })
            // Cambio de carpeta: un modelo ya cargado (mmap) sigue leyendo el archivo viejo hasta que se suelta.
            dir(entry.pair).deleteRecursively()
            if (!dir.renameTo(dir(entry.pair))) throw IOException("${entry.pair}: rename failed")
            _installed.value = scanInstalled()
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Versión del modelo instalado («3.1»); null si no está o se bajó antes de guardar versiones (≤ 1.6.0 Dev). */
    fun version(pair: LangPair): String? = File(dir(pair), VERSION).takeIf { it.exists() }?.readText()?.trim()

    /** Falta, o Mozilla publicó una versión más nueva que la instalada. */
    fun needsDownload(entry: ModelEntry): Boolean = entry.pair !in installed.value ||
        version(entry.pair)?.let { ModelCatalog.compareVersions(entry.version, it) > 0 } == true

    fun delete(pair: LangPair) {
        dir(pair).deleteRecursively()
        _installed.value = scanInstalled()
    }

    private suspend fun downloadVerified(url: String, target: File, hash: String, onBytes: suspend (Long) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(request(url)).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var pending = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        pending += n
                        if (pending >= 256 * 1024) { onBytes(pending); pending = 0 }
                    }
                    onBytes(pending)
                }
            }
        }
        if (digest.digest().hex() != hash) throw IOException("${target.name}: hash mismatch")
    }

    /**
     * Con User-Agent propio: la CDN de Mozilla responde 406 al de Chrome móvil que el cliente compartido pone
     * para las redes sociales. Y a Mozilla no hace falta hacerse pasar por un navegador.
     */
    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", userAgent).build()

    private fun scanInstalled(): Set<LangPair> =
        root.listFiles().orEmpty().filter { !it.name.endsWith(STAGING) && File(it, READY).exists() }.mapNotNull { LangPair.parse(it.name) }.toSet()

    companion object {
        private const val READY = "ready"
        private const val VERSION = "version"
        private const val STAGING = ".new"
        private const val CATALOG_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
            }
            return digest.digest().hex()
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    }
}
