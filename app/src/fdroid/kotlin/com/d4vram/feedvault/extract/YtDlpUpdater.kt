package com.d4vram.feedvault.extract

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.d4vram.feedvault.BuildConfig
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.openpgp.PGPPublicKeyRingCollection
import org.bouncycastle.openpgp.PGPSignatureList
import org.bouncycastle.openpgp.PGPUtil
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory
import org.bouncycastle.openpgp.operator.bc.BcKeyFingerprintCalculator
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider

/**
 * Actualiza yt-dlp desde sus releases de GitHub (D-021). El updater de la librería no comprueba nada;
 * este solo cambia el archivo si su SHA-256 está en `SHA2-256SUMS` y esa lista lleva la firma GPG de yt-dlp
 * (clave pública empaquetada en `assets/yt-dlp-public.key`). Si algo falla, se queda el que había.
 */
class YtDlpUpdater(
    private val context: Context,
    private val client: OkHttpClient,
    private val baseUrl: String = "https://github.com/yt-dlp/yt-dlp/releases",
) : VideoTool {
    private val prefs = context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)

    override var autoUpdate: Boolean
        get() = prefs.getBoolean(AUTO, BuildConfig.YTDLP_AUTO_UPDATE)
        set(value) {
            prefs.edit().putBoolean(AUTO, value).apply()
            schedule(context, value)
        }

    override fun scheduleUpdates() = schedule(context, autoUpdate)

    override suspend fun version(): String? = runInterruptible(Dispatchers.IO) {
        runCatching {
            YoutubeDL.getInstance().init(context)
            YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList()).addOption("--version")).out.trim().ifEmpty { null }
        }.getOrNull()
    }

    override suspend fun updateNow(): UpdateOutcome = withContext(Dispatchers.IO) {
        try {
            // /releases/latest redirige a /releases/tag/<versión>: sin la API de GitHub ni su límite de peticiones.
            val tag = client.newCall(Request.Builder().url("$baseUrl/latest").build()).execute()
                .use { it.request.url.pathSegments.last() }
            val current = version()
            // Versiones con fecha (2026.11.23): una más antigua tampoco se instala, aunque venga firmada.
            if (current != null && tag <= current) return@withContext UpdateOutcome.UpToDate(current)
            val sums = download("$baseUrl/download/$tag/SHA2-256SUMS", 64 * 1024)
            val sig = download("$baseUrl/download/$tag/SHA2-256SUMS.sig", 64 * 1024)
            val binary = download("$baseUrl/download/$tag/$BINARY", 30L * 1024 * 1024)
            context.assets.open(KEY_ASSET).use { key ->
                if (!YtDlpVerifier.signatureValid(sums, sig, key)) return@withContext UpdateOutcome.Failed("bad signature")
            }
            if (YtDlpVerifier.expectedSha256(String(sums), BINARY) != YtDlpVerifier.sha256(binary)) {
                return@withContext UpdateOutcome.Failed("bad checksum")
            }
            install(binary)
            UpdateOutcome.Updated(tag)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            UpdateOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun download(url: String, max: Long): ByteArray =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
            val body = response.body
            if (body.contentLength() > max) throw java.io.IOException("too big")
            body.source().use { s -> s.readByteArray().also { if (it.size > max) throw java.io.IOException("too big") } }
        }

    /** Escribe al lado y renombra: un Python que esté bajando un vídeo sigue con el archivo viejo abierto. */
    private fun install(binary: ByteArray) {
        YoutubeDL.getInstance().init(context) // crea la carpeta; init no pisa un yt-dlp que ya exista
        val target = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
        val temp = File(target.parentFile, "${target.name}.new")
        temp.writeBytes(binary)
        if (!temp.renameTo(target)) { temp.delete(); throw java.io.IOException("rename failed") }
    }

    companion object {
        private const val AUTO = "auto_update"
        private const val BINARY = "yt-dlp" // el zipapp de Python: el que usa la librería
        private const val KEY_ASSET = "yt-dlp-public.key"
        private const val WORK = "ytdlp-update"

        /** Programa (o quita) la comprobación diaria. KEEP: abrir la app no reinicia el contador. */
        fun schedule(context: Context, on: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!on) return run { wm.cancelUniqueWork(WORK) }
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.UNMETERED))
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val outcome = YtDlpUpdater(applicationContext, Http.client()).updateNow()
            return if (outcome is UpdateOutcome.Failed) Result.retry() else Result.success()
        }
    }
}

/** La parte que se puede probar sin móvil: firma GPG y SHA-256. */
object YtDlpVerifier {
    /** true si [sig] es una firma válida de [data] hecha con alguna clave de [publicKey]. */
    fun signatureValid(data: ByteArray, sig: ByteArray, publicKey: InputStream): Boolean = runCatching {
        val keys = PGPPublicKeyRingCollection(PGPUtil.getDecoderStream(publicKey), BcKeyFingerprintCalculator())
        val signature = (BcPGPObjectFactory(PGPUtil.getDecoderStream(sig.inputStream())).nextObject() as PGPSignatureList)[0]
        val key = keys.getPublicKey(signature.keyID) ?: return false
        signature.init(BcPGPContentVerifierBuilderProvider(), key)
        signature.update(data)
        signature.verify()
    }.getOrDefault(false)

    /** Línea `<sha256>  <nombre>` de SHA2-256SUMS. */
    fun expectedSha256(sums: String, name: String): String? =
        sums.lineSequence().map { it.trim().split(Regex("""\s+\*?""")) }
            .firstOrNull { it.size == 2 && it[1] == name }?.get(0)?.lowercase()

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
