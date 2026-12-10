package com.d4vram.feedvault.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.d4vram.feedvault.BuildConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Qué está haciendo el actualizador, para el diálogo. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    /** Descargado y verificado: esperando a que el usuario confirme en el aviso del sistema. */
    data object Installing : UpdateState
    data class Failed(val problem: UpdateProblem) : UpdateState
}

enum class UpdateProblem { NETWORK, CORRUPT, SIGNATURE, INSTALL }

sealed interface CheckResult {
    data class Available(val release: Release) : CheckResult
    data object UpToDate : CheckResult
    data object Failed : CheckResult
}

/**
 * Actualizador propio (D-047), solo en la build de GitHub. Pregunta a la API de GitHub por la última release
 * (los borradores y las prereleases no cuentan), baja el APK de este móvil, comprueba tamaño, SHA-256 y que esté
 * firmado con la misma clave que la app instalada, y se lo pasa a PackageInstaller: Android pide confirmación.
 * Sin servidor propio: solo habla con api.github.com y la descarga de la release.
 */
class AppUpdater(
    private val context: Context,
    private val client: OkHttpClient,
    private val apiUrl: String = "https://api.github.com/repos/D4vRAM369/FeedVault/releases/latest",
) {
    private val prefs = context.getSharedPreferences("updater", Context.MODE_PRIVATE)
    /** Vive lo que el proceso: girar la pantalla o cerrar el diálogo no corta la descarga. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Última versión nueva encontrada en este proceso (null: no hay o no se ha mirado). */
    private val _available = MutableStateFlow<Release?>(null)
    val available: StateFlow<Release?> = _available.asStateFlow()

    /** La release cuyo diálogo está abierto. Vive aquí (no en la pantalla) para que girar el móvil no lo cierre. */
    private val _prompt = MutableStateFlow<Release?>(null)
    val prompt: StateFlow<Release?> = _prompt.asStateFlow()

    fun showDialog(release: Release) { _prompt.value = release }

    var enabled: Boolean
        get() = prefs.getBoolean(ENABLED, true)
        set(value) = prefs.edit().putBoolean(ENABLED, value).apply()

    /**
     * Mira si hay versión nueva. Sin [force], como mucho una vez cada 6 h y nada si está apagado;
     * dentro de esas 6 h devuelve lo último que encontró. La hora solo se guarda si GitHub respondió.
     */
    suspend fun check(force: Boolean = false): CheckResult = withContext(Dispatchers.IO) {
        if (!force && !enabled) return@withContext CheckResult.UpToDate
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(LAST_CHECK, 0) < CHECK_EVERY_MS) {
            return@withContext _available.value?.let { CheckResult.Available(it) } ?: CheckResult.UpToDate
        }
        try {
            val request = Request.Builder().url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "FeedVault/${BuildConfig.VERSION_NAME}")
                .build()
            val json = client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}") // 403/429: límite de la API; se reintenta en la próxima
                r.body.string()
            }
            val spanish = context.resources.configuration.locales[0].language == "es"
            val release = UpdateLogic.parseRelease(json, Build.SUPPORTED_ABIS.toList(), spanish)
                ?.takeIf { UpdateLogic.isNewer(it.version, BuildConfig.VERSION_NAME) }
            prefs.edit().putLong(LAST_CHECK, now).apply()
            _available.value = release
            release?.let { CheckResult.Available(it) } ?: CheckResult.UpToDate
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            CheckResult.Failed
        }
    }

    /** true si se puede abrir el diálogo solo: no se pospuso esta versión hace menos de 24 h. */
    fun shouldPrompt(release: Release): Boolean =
        prefs.getString(SNOOZED_VERSION, null) != release.version || System.currentTimeMillis() >= prefs.getLong(SNOOZED_UNTIL, 0)

    /** Al reanudar la app: comprueba (respetando las 6 h) y abre el diálogo si hay versión nueva no pospuesta. */
    suspend fun checkAndPrompt() {
        val result = check()
        if (result is CheckResult.Available && shouldPrompt(result.release)) showDialog(result.release)
    }

    /** «Más tarde»: no vuelve a preguntar por esta versión en 24 h (en Ajustes sigue la fila para instalarla). */
    fun snooze(release: Release) {
        prefs.edit().putString(SNOOZED_VERSION, release.version).putLong(SNOOZED_UNTIL, System.currentTimeMillis() + SNOOZE_MS).apply()
        _prompt.value = null
        if (_state.value is UpdateState.Failed) _state.value = UpdateState.Idle
    }

    /** Descarga, verifica e instala. Un segundo toque mientras va no lanza otra descarga. */
    fun update(release: Release) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Downloading(0)
            val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
            val apk = File(dir, release.apkName)
            val problem = try {
                download(release, apk)
                if (!signerMatches(apk)) UpdateProblem.SIGNATURE else { install(apk); null }
            } catch (e: CorruptDownload) {
                UpdateProblem.CORRUPT
            } catch (e: IOException) {
                UpdateProblem.NETWORK
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                UpdateProblem.INSTALL
            }
            if (problem != null) {
                dir.deleteRecursively() // nada a medias ni sin verificar se queda en el móvil
                _state.value = UpdateState.Failed(problem)
            }
        }
    }

    /** Lo llama [InstallReceiver]: [aborted] = el usuario canceló el aviso del sistema (vuelve el diálogo tal cual). */
    internal fun installFinished(aborted: Boolean) {
        File(context.cacheDir, "update").deleteRecursively()
        _state.value = if (aborted) UpdateState.Idle else UpdateState.Failed(UpdateProblem.INSTALL)
    }

    private class CorruptDownload : Exception()

    /** Escribe en disco calculando el SHA-256 a la vez. Tamaño o hash distintos → [CorruptDownload]. */
    private fun download(release: Release, target: File) {
        client.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            val buffer = ByteArray(64 * 1024)
            response.body.byteStream().use { input ->
                target.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        written += n
                        if (written > release.size) throw CorruptDownload() // más grande de lo anunciado: se corta ya
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        _state.value = UpdateState.Downloading((written * 100 / release.size).toInt())
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != release.size || sha != release.sha256) throw CorruptDownload()
        }
    }

    /**
     * El APK es de esta misma app (mismo paquete) y está firmado con la misma clave que la instalada.
     * En la Dev (paquete .dev, clave debug) siempre es false: nunca instala encima de la app diaria.
     */
    private fun signerMatches(apk: File): Boolean {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(apk.path, signingFlag()) ?: return false
        if (archive.packageName != context.packageName) return false
        val mine = signers(pm.getPackageInfo(context.packageName, signingFlag()))
        return mine.isNotEmpty() && signers(archive) == mine
    }

    @Suppress("DEPRECATION")
    private fun signingFlag() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return sigs.orEmpty().map { it.toCharsString() }.toSet()
    }

    /** Sesión de PackageInstaller: no hace falta FileProvider. El resultado llega a [InstallReceiver]. */
    private fun install(apk: File) {
        _state.value = UpdateState.Installing
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // MUTABLE: el sistema añade el estado y el intent de confirmación. Explícito a nuestro receptor.
            val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    private companion object {
        const val ENABLED = "enabled"
        const val LAST_CHECK = "last_check"
        const val SNOOZED_VERSION = "snoozed_version"
        const val SNOOZED_UNTIL = "snoozed_until"
        const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
        const val SNOOZE_MS = 24 * 60 * 60 * 1000L
    }
}
