package com.d4vram.feedvault.share

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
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
        readyScript = PageCapture.readyScript(network, url)
        val name = network.displayName()
        if (auto && savedInstanceState == null) lifecycleScope.launch { autoSave(container, postId) }
        setContent {
            AppTheme(this, container.settings) {
                val cs = MaterialTheme.colorScheme
                Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), { finish() }, tint = cs.onSurface)
                        Text(stringResource(R.string.reader_complete_from, name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Button(onClick = { save(container, postId, auto) }, enabled = loaded && !saving, modifier = Modifier.padding(end = 8.dp)) {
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
            override fun onPageFinished(view: WebView, finishedUrl: String) { loaded = true }
        }
        loadUrl(url)
        webView = this
    }

    /** Mira cada medio segundo si el post ya está pintado; solo lee el DOM, no toca la página. */
    private suspend fun autoSave(container: com.d4vram.feedvault.AppContainer, postId: Long) {
        // Quora puede enseñar antes el reto de Cloudflare («Just a moment…»), que resuelve el usuario: más margen.
        val end = System.currentTimeMillis() + if (network == Network.QUORA) QUORA_TIMEOUT_MS else AUTO_TIMEOUT_MS
        while (System.currentTimeMillis() < end) {
            delay(500)
            if (saving) return // el usuario pulsó Guardar
            if (loaded && hasPost()) return save(container, postId, auto = true)
        }
        Toast.makeText(this, getString(R.string.capture_timeout, network.displayName()), Toast.LENGTH_LONG).show()
        finish()
    }

    private suspend fun hasPost(): Boolean = suspendCancellableCoroutine { cont ->
        val view = webView ?: return@suspendCancellableCoroutine cont.resume(false)
        view.evaluateJavascript(readyScript) { cont.resume(it == "true") }
    }

    private fun save(container: com.d4vram.feedvault.AppContainer, postId: Long, auto: Boolean) {
        val view = webView ?: return
        saving = true
        val pageUrl = view.url
        view.evaluateJavascript("document.documentElement.outerHTML") { result ->
            // evaluateJavascript devuelve el valor como literal JSON: una cadena entre comillas y con escapes.
            val html = runCatching { JSONArray("[$result]").getString(0) }.getOrDefault("")
            // Solo en la Dev: la última captura, para ajustar el lector si la red cambia su HTML.
            if (BuildConfig.DEBUG) runCatching { File(filesDir, "capture-last.html").writeText(html) }
            lifecycleScope.launch {
                val status = runCatching { PageCapture(container.postDao, container.mediaDownloader).save(postId, html, pageUrl) }.getOrNull()
                saving = false
                val message = when (status) {
                    null -> R.string.capture_not_found
                    SaveStatus.OK -> R.string.capture_saved
                    else -> R.string.capture_saved_partial
                }
                Toast.makeText(this@CaptureActivity, getString(message, network.displayName()), Toast.LENGTH_SHORT).show()
                if (status != null || auto) finish()
            }
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_POST = "post_id"
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUTO = "auto"
        private const val EXTRA_NETWORK = "network"
        private const val AUTO_TIMEOUT_MS = 20_000L
        private const val QUORA_TIMEOUT_MS = 60_000L

        fun intent(context: Context, postId: Long, network: Network, url: String, auto: Boolean = false): Intent =
            Intent(context, CaptureActivity::class.java).putExtra(EXTRA_POST, postId).putExtra(EXTRA_NETWORK, network.name)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_AUTO, auto)
    }
}
