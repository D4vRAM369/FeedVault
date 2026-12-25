package com.d4vram.feedvault.share

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.d4vram.feedvault.AppTheme
import com.d4vram.feedvault.BuildConfig
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.PageCapture
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.components.FvIconButton
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray

/**
 * «Completar desde Reddit/Threads/Quora» (D-015, D-027): el post en un WebView visible, tal cual lo sirve la red a un navegador.
 * No se toca el User-Agent ni se inyecta nada mientras carga; al pulsar Guardar se lee el HTML ya pintado.
 * Las cookies y el almacenamiento web se borran al salir: cada captura empieza limpia.
 * Con [EXTRA_AUTO] (al compartir) se guarda sola en cuanto aparece el post; si en
 * [AUTO_TIMEOUT_MS] no aparece (login, red lenta), se cierra y el post queda como lo deje ExtractWorker.
 */
class CaptureActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var loaded by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var network = Network.REDDIT
    private var readyScript = ""

    @SuppressLint("SetJavaScriptEnabled") // ni Reddit ni Threads pintan el post sin JS
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as FeedVaultApp).container
        val postId = intent.getLongExtra(EXTRA_POST, -1L)
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        val auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        network = Network.valueOf(intent.getStringExtra(EXTRA_NETWORK) ?: Network.REDDIT.name)
        readyScript = PageCapture.readyScript(network)
        val name = network.displayName()
        if (auto && savedInstanceState == null) lifecycleScope.launch { autoSave(container, postId) }
        setContent {
            AppTheme(this, container.settings) {
                val cs = MaterialTheme.colorScheme
                Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), { finish() }, tint = cs.onSurface)
                        Text(stringResource(R.string.reader_complete_from, name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Button(onClick = { save(container, postId) }, enabled = loaded && !saving, modifier = Modifier.padding(end = 8.dp)) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                    Text(
                        if (auto) stringResource(R.string.capture_hint_auto, name) else stringResource(R.string.capture_hint), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AndroidView(factory = { context -> page(context, url) }, modifier = Modifier.fillMaxSize())
                        if (saving) CircularProgressIndicator()
                    }
                }
            }
        }
    }

    private fun page(context: Context, url: String) = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, finishedUrl: String) {
                if (BuildConfig.DEBUG) Log.d("FeedVaultCapture", "page $finishedUrl")
                loaded = true
                // «Abrir X» de la web lleva a Google Play por una redirección del servidor, que shouldOverrideUrlLoading
                // no siempre ve: si la página acabó fuera de X, se vuelve al tuit.
                if (network == Network.X && !isXHost(android.net.Uri.parse(finishedUrl).host)) view.loadUrl(url)
                // X: se rechazan solas las cookies no necesarias, lo más privado.
                PageCapture.consentScript(network)?.let { view.evaluateJavascript(it, null) }
            }

            // La web de Threads intenta abrir su app (`barcelona://…`, `intent://…`): en un WebView eso es una página de
            // error que tapa el post. Solo se navega por http(s); lo demás se ignora y la página sigue donde estaba.
            // x.com, además, manda el WebView a su ficha de Google Play: X no sale de sus dominios.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme !in setOf("http", "https") || (network == Network.X && !isXHost(request.url.host))
        }
        loadUrl(url)
        webView = this
    }

    /**
     * Mira cada medio segundo si el post ya está pintado. Si la página se recarga (al rechazar las cookies) o el
     * guardado no encuentra el post, sigue mirando hasta el tiempo límite en vez de rendirse.
     */
    private suspend fun autoSave(container: com.d4vram.feedvault.AppContainer, postId: Long) {
        // Quora puede enseñar antes el reto de Cloudflare («Just a moment…») o su banner de cookies: más margen.
        val end = System.currentTimeMillis() + if (network == Network.QUORA) QUORA_TIMEOUT_MS else AUTO_TIMEOUT_MS
        while (System.currentTimeMillis() < end) {
            delay(500)
            if (saving) return // el usuario pulsó Guardar
            // Era un repetido y ExtractWorker lo borró: reintentar no sirve, el que cuenta es el que ya estaba.
            if (container.postDao.getById(postId) == null) {
                Toast.makeText(this, getString(R.string.share_already_saved), Toast.LENGTH_SHORT).show()
                return finish()
            }
            // El banner de cookies de X puede salir tarde: se rechaza en cada vuelta.
            PageCapture.consentScript(network)?.let { js(it) }
            if (loaded && hasPost()) {
                expandAndSettle()
                if (!hasPost()) continue // el banner de cookies apareció mientras se desplegaba: a esperar al usuario
                if (saveNow(container, postId) != null) return finish()
            }
        }
        Toast.makeText(this, getString(R.string.capture_timeout, network.displayName()), Toast.LENGTH_LONG).show()
        finish()
    }

    private suspend fun hasPost(): Boolean = suspendCancellableCoroutine { cont ->
        val view = webView ?: return@suspendCancellableCoroutine cont.resume(false)
        view.evaluateJavascript(readyScript) { cont.resume(it == "true") }
    }

    /**
     * Quora recorta las respuestas largas («(more)») y carga las imágenes al hacer scroll: se despliega lo recortado
     * (nunca se toca el banner de cookies) y se espera a que el texto deje de crecer, como mucho [SETTLE_MS].
     */
    private suspend fun expandAndSettle() {
        val script = PageCapture.expandScript(network) ?: return
        var last = -1
        var stable = 0
        val end = System.currentTimeMillis() + SETTLE_MS
        while (stable < 2 && System.currentTimeMillis() < end) {
            val length = js(script).toIntOrNull() ?: return
            stable = if (length == last) stable + 1 else 0
            last = length
            delay(700)
        }
    }

    private suspend fun js(script: String): String = suspendCancellableCoroutine { cont ->
        val view = webView ?: return@suspendCancellableCoroutine cont.resume("")
        view.evaluateJavascript(script) { cont.resume(it ?: "") }
    }

    /** Lee el HTML ya pintado y lo guarda. null = no se encontró el post (página de reto, error, aún cargando). */
    private suspend fun saveNow(container: com.d4vram.feedvault.AppContainer, postId: Long): SaveStatus? {
        val pageUrl = webView?.url ?: return null
        saving = true
        // evaluateJavascript devuelve el valor como literal JSON: una cadena entre comillas y con escapes.
        val html = runCatching { JSONArray("[${js("document.documentElement.outerHTML")}]").getString(0) }.getOrDefault("")
        // Solo en la Dev: la última captura, para ajustar el lector si la red cambia su HTML.
        if (BuildConfig.DEBUG) runCatching { File(filesDir, "capture-last.html").writeText(html) }
        val status = runCatching { PageCapture(container.postDao, container.mediaDownloader).save(postId, html, pageUrl) }
            .onFailure { Log.w("FeedVaultCapture", "capture save failed (${html.length} chars)", it) }.getOrNull()
        saving = false
        if (status != null) {
            val message = if (status == SaveStatus.OK) R.string.capture_saved else R.string.capture_saved_partial
            Toast.makeText(this, getString(message, network.displayName()), Toast.LENGTH_SHORT).show()
        }
        return status
    }

    /** Botón Guardar: lo mismo que el automático, pero si no encuentra el post lo dice y deja la ventana abierta. */
    private fun save(container: com.d4vram.feedvault.AppContainer, postId: Long) {
        if (saving) return
        lifecycleScope.launch {
            saving = true
            expandAndSettle()
            if (saveNow(container, postId) != null) finish()
            else Toast.makeText(this@CaptureActivity, getString(R.string.capture_not_found), Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Cada captura empieza limpia (D-015), salvo las cookies de Quora: guardan lo que el usuario eligió en su banner
     * de privacidad (y el reto de Cloudflare ya pasado). Sin esto, el banner salía en cada captura (error #23).
     */
    override fun onDestroy() {
        val pageUrl = webView?.url
        webView?.destroy()
        webView = null
        val cookies = CookieManager.getInstance()
        // La página al final: lo que acaba de elegir el usuario manda sobre lo guardado antes.
        val keep = keptQuoraCookies((KEEP_COOKIES_FOR + listOfNotNull(pageUrl?.takeIf(::keepsStorage))).map { cookies.getCookie(it) })
        cookies.removeAllCookies {
            keep.forEach { cookies.setCookie("https://www.quora.com", it) }
            cookies.flush()
        }
        // El gestor de consentimiento de Quora también guarda la elección en el almacenamiento web (localStorage):
        // se borra el de todas las webs menos el suyo. Antes se borraba todo y el banner volvía (error #24).
        val storage = WebStorage.getInstance()
        storage.getOrigins { origins ->
            origins?.keys?.map { it.toString() }?.filterNot(::keepsStorage)?.forEach(storage::deleteOrigin)
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_POST = "post_id"
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUTO = "auto"
        private const val EXTRA_NETWORK = "network"
        private const val AUTO_TIMEOUT_MS = 20_000L
        private const val QUORA_TIMEOUT_MS = 60_000L
        private const val SETTLE_MS = 8_000L
        // Dónde se leen las cookies de Quora al cerrar (además de la página abierta). Se guardan para todo *.quora.com.
        private val KEEP_COOKIES_FOR = listOf("https://www.quora.com", "https://es.quora.com", "https://quora.com")

        fun intent(context: Context, postId: Long, network: Network, url: String, auto: Boolean = false): Intent =
            Intent(context, CaptureActivity::class.java).putExtra(EXTRA_POST, postId).putExtra(EXTRA_NETWORK, network.name)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_AUTO, auto)
    }
}

internal fun isXHost(host: String?): Boolean =
    host != null && listOf("x.com", "twitter.com").any { host == it || host.endsWith(".$it") }

/** Orígenes cuyo almacenamiento web sobrevive a la captura: Quora y su gestor de consentimiento (OneTrust). */
internal fun keepsStorage(origin: String): Boolean {
    val host = origin.substringAfter("://").substringBefore('/').substringBefore(':')
    return listOf("quora.com", "cookielaw.org", "onetrust.com").any { host == it || host.endsWith(".$it") }
}

/**
 * Cookies de Quora que sobreviven a la captura, para todo `*.quora.com`: los espacios viven en su propio subdominio
 * (`espacio.quora.com`) y una cookie de un solo host no les llegaba, así que el banner volvía (error #25).
 * [headers]: lo que devuelve `getCookie` por cada URL; si un nombre se repite, gana el último.
 */
internal fun keptQuoraCookies(headers: List<String?>): List<String> =
    headers.filterNotNull().flatMap { it.split("; ") }.filter { '=' in it }
        .associateBy { it.substringBefore('=') }.values
        .map { "$it; Domain=quora.com; Path=/; Max-Age=31536000; Secure" }
