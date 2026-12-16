package com.d4vram.feedvault.share

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.AppTheme
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.PageCapture
import com.d4vram.feedvault.save.SaveOutcome
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.VaultGlyph
import com.d4vram.feedvault.ui.components.categoryIcon
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Recibe «Compartir → FeedVault». Transparente: guarda y muestra una hoja encima de la app de la que
 * viene (progreso, guardado o fallido, categoría opcional). Al terminar bien se cierra sola a los 3 s.
 * La extracción sigue en ExtractWorker aunque se cierre antes.
 */
class ShareActivity : ComponentActivity() {
    companion object {
        /** Guardar un enlace desde dentro de la app (titular de una portada): igual que compartirlo desde otra. */
        fun saveLink(context: Context, url: String): Intent =
            Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    }

    private val _outcome = MutableStateFlow<SaveOutcome?>(null)
    /** Resultado de guardar (null mientras se inserta). Público para los tests. */
    val outcome: StateFlow<SaveOutcome?> = _outcome

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as FeedVaultApp).container
        save(intent)
        setContent {
            AppTheme(this, container.settings) {
                val outcome by outcome.collectAsStateWithLifecycle()
                // key: un segundo enlace empieza una hoja nueva (cuenta atrás y progreso desde cero).
                outcome?.let { key(it) { ShareSheet(container, it, onClose = ::finish, onOpen = { id -> startActivity(MainActivity.openPost(this, id)); finish() }) } }
            }
        }
    }

    /** Otro «Compartir» mientras la hoja sigue abierta llega aquí, no a onCreate: se guarda igual. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        save(intent)
    }

    private fun save(intent: Intent) {
        val container = (application as FeedVaultApp).container
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val streams = intent.sharedStreams()
        val resolver = contentResolver
        // El guardado corre fuera de la hoja (appScope): cerrarla no lo cancela. Solo el aviso depende de ella.
        val saving = container.appScope.async {
            container.shareLock.withLock {
                if (streams.isEmpty()) container.saveRepository.save(text) else {
                    // Vídeo o foto como archivo (p. ej. una historia bajada con otra app): eso ya es la copia.
                    container.saveRepository.saveFiles(text, copySharedFiles(resolver, streams, container.sharedFilesDir, intent.type))
                }
            }
        }
        lifecycleScope.launch {
            val result = saving.await()
            val postId = (result as? SaveOutcome.Enqueued)?.postId ?: (result as? SaveOutcome.AlreadySaved)?.postId
            val capture = postId?.let { container.postDao.getById(it) }?.takeIf { needsCapture(result, it) }
            if (capture != null) {
                startActivity(CaptureActivity.intent(this@ShareActivity, capture.id, capture.network, capture.canonicalUrl, auto = true))
                finish()
            } else {
                _outcome.value = result
            }
        }
    }
}

/**
 * Reddit y Threads van a la captura visible, que se guarda sola al aparecer el post (D-015): si es nuevo, y también
 * si ya estaba pero sin copia completa (PARCIAL o FALLIDO), porque volver a compartir es pedir otro intento.
 * Uno OK o aún PENDIENTE muestra el aviso normal.
 */
internal fun needsCapture(result: SaveOutcome, post: com.d4vram.feedvault.data.Post): Boolean =
    PageCapture.supports(post.network) &&
        (result is SaveOutcome.Enqueued || post.status == SaveStatus.PARTIAL || post.status == SaveStatus.FAILED)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(container: AppContainer, outcome: SaveOutcome, onClose: () -> Unit, onOpen: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val postId = when (outcome) {
        is SaveOutcome.Enqueued -> outcome.postId
        is SaveOutcome.AlreadySaved -> outcome.postId
        SaveOutcome.NoUrl -> null
    }
    val post by (postId?.let { container.postDao.observeWithMedia(it) } ?: kotlinx.coroutines.flow.flowOf(null)).collectAsStateWithLifecycle(null)
    val categories by container.postDao.observeCategories().collectAsStateWithLifecycle(emptyList())
    val status = post?.post?.status
    val failed = outcome == SaveOutcome.NoUrl || status == SaveStatus.FAILED
    val done = !failed && (outcome is SaveOutcome.AlreadySaved || status == SaveStatus.OK || status == SaveStatus.PARTIAL)
    val categoryId = post?.post?.categoryId

    // Tuit de X recién guardado como PARCIAL (casi siempre un tuit largo que el CDN corta): se abre la captura
    // visible para leer el texto entero de x.com. Los medios del CDN se quedan.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(status) {
        val p = post?.post ?: return@LaunchedEffect
        if (outcome is SaveOutcome.Enqueued && status == SaveStatus.PARTIAL && PageCapture.completesText(p.network)) {
            context.startActivity(CaptureActivity.intent(context, p.id, p.network, p.canonicalUrl, auto = true))
            onClose()
        }
    }

    // Cuenta atrás al terminar; elegir categoría la reinicia (clave) para no cerrarse en mitad del gesto.
    var left by androidx.compose.runtime.remember { mutableIntStateOf(3) }
    LaunchedEffect(done, categoryId) {
        if (!done) return@LaunchedEffect
        for (s in 3 downTo 1) { left = s; delay(1000) }
        onClose()
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).background(cs.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    VaultGlyph(Modifier.size(34.dp), color = cs.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    val title = when {
                        failed -> R.string.share_failed
                        outcome is SaveOutcome.AlreadySaved -> R.string.share_already_saved
                        done -> R.string.share_saved
                        else -> R.string.share_saving
                    }
                    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    val sub = post?.let { p ->
                        listOfNotNull(p.post.network.displayName(), p.post.authorHandle, if (done) mediaSummary(p.media.size) else null).joinToString(" · ")
                    } ?: if (outcome == SaveOutcome.NoUrl) stringResource(R.string.share_no_link) else ""
                    Text(sub, style = FeedVaultText.meta, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when {
                    done -> Badge(R.drawable.ic_check, cs.primaryContainer, cs.onPrimaryContainer)
                    failed -> Badge(R.drawable.ic_priority_high, cs.errorContainer, cs.onErrorContainer)
                }
            }
            if (!done && !failed) LinearProgressIndicator(Modifier.padding(horizontal = 20.dp).fillMaxWidth())
            if (failed) {
                Text(
                    stringResource(if (postId == null) R.string.share_failed_no_link_body else R.string.share_failed_body),
                    style = FeedVaultText.meta, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                )
            } else if (postId != null && categories.isNotEmpty()) {
                Text(stringResource(R.string.share_category).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories, key = { it.id }) { cat ->
                        val on = cat.id == categoryId
                        val colors = categoryColors(CategoryHue.fromArgb(cat.colorArgb))
                        Surface(
                            onClick = { scope.launch { container.organizeRepository.moveTo(postId, if (on) null else cat.id) } },
                            shape = RoundedCornerShape(10.dp),
                            color = if (on) colors.tint else Color.Transparent,
                            contentColor = if (on) colors.ink else cs.onSurface,
                            modifier = Modifier.height(40.dp).then(if (on) Modifier else Modifier.border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))),
                        ) {
                            Row(Modifier.padding(start = 12.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FvIcon(categoryIcon(cat.icon), null, tint = colors.dot, size = 18.dp)
                                Text(cat.name, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        failed -> ""
                        done -> pluralStringResource(R.plurals.share_closes_in, left, left)
                        else -> stringResource(R.string.share_keep_using)
                    },
                    style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (failed && postId != null) {
                    TextButton(onClick = { scope.launch { container.saveRepository.retry(postId) } }) { Text(stringResource(R.string.action_retry)) }
                } else if (postId != null) {
                    TextButton(onClick = { onOpen(postId) }) { Text(stringResource(R.string.share_open)) }
                }
                Button(onClick = onClose) { Text(stringResource(R.string.share_done)) }
            }
        }
    }
}

@Composable
private fun Badge(icon: Int, bg: Color, fg: Color) =
    Box(Modifier.size(40.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) { FvIcon(icon, null, tint = fg) }

@Composable
private fun mediaSummary(n: Int): String =
    if (n == 0) stringResource(R.string.share_text_only) else pluralStringResource(R.plurals.share_text_and_media, n, n)
