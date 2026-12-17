package com.d4vram.feedvault.ui.reader

import android.content.ClipData
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.d4vram.feedvault.model.InlineMedia
import com.d4vram.feedvault.model.Markdown
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.ui.components.CategoryTab
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.MediaPill
import com.d4vram.feedvault.ui.components.NetworkBadge
import com.d4vram.feedvault.ui.components.PostUi
import com.d4vram.feedvault.ui.components.displayRatio
import com.d4vram.feedvault.ui.components.localFile
import com.d4vram.feedvault.ui.components.mediaFileOf
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.organize.OrganizeMode
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.format.initials
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.LocalNoteFont
import com.d4vram.feedvault.ui.theme.MediaScrim
import com.d4vram.feedvault.ui.theme.Motion
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlinx.coroutines.launch
import java.io.File

/** Lo que el lector necesita hacer fuera de sí mismo (intents del sistema y navegación). */
class ReaderActions(
    val back: () -> Unit,
    val openOriginal: (String) -> Unit,
    val share: (String) -> Unit,
    val organize: (OrganizeMode) -> Unit,
    /** Abre el post en el WebView de captura asistida (Reddit sin API). */
    val completeFromPage: (postId: Long, network: com.d4vram.feedvault.model.Network, url: String) -> Unit = { _, _, _ -> },
    /** Abre Consejos (historia de Instagram sin copia completa). */
    val openTips: () -> Unit = {},
    /** Aviso abajo; con la acción, botón «Deshacer». */
    val notify: (String, (() -> Unit)?) -> Unit = { _, _ -> },
)

@Composable
fun ReaderScreen(ui: ReaderUi, vm: ReaderViewModel, actions: ReaderActions) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
        val ready = ui as? ReaderUi.Ready
        val highlights by vm.highlights.collectAsStateWithLifecycle()
        var highlightList by rememberSaveable { mutableStateOf(false) }
        TopBar(ready?.state?.item, actions, onFavorite = { vm.setFavorite(it) }, highlights.size) { highlightList = true }
        when (ui) {
            ReaderUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            ReaderUi.Gone -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.reader_gone), style = MaterialTheme.typography.titleLarge)
            }
            is ReaderUi.Ready -> ReaderBody(ui.state, vm, actions, highlights, highlightList) { highlightList = false }
        }
    }
}

@Composable
private fun TopBar(item: PostUi?, actions: ReaderActions, onFavorite: (Boolean) -> Unit, highlightCount: Int, onHighlights: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), actions.back, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        if (item != null) {
            // Solo con subrayados: sin ellos, el botón sería ruido.
            if (highlightCount > 0) androidx.compose.material3.BadgedBox(
                badge = { androidx.compose.material3.Badge { Text("$highlightCount") } },
                modifier = Modifier.padding(end = 4.dp),
            ) { FvIconButton(R.drawable.ic_ink_highlighter, stringResource(R.string.highlights_open), onHighlights) }
            val fav = item.post.favorite
            FvIconButton(
                if (fav) R.drawable.ic_favorite_fill else R.drawable.ic_favorite,
                stringResource(if (fav) R.string.favorite_remove else R.string.favorite_add),
                { onFavorite(!fav) },
                tint = if (fav) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Compartir: el enlace (como siempre) o la tarjeta con el post como imagen.
            var menu by remember { mutableStateOf(false) }
            var card by remember { mutableStateOf(false) }
            Box {
                FvIconButton(R.drawable.ic_share, stringResource(R.string.action_share_menu), { menu = true })
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_share)) },
                        onClick = { menu = false; actions.share(item.post.originalUrl) },
                        leadingIcon = { FvIcon(R.drawable.ic_share, null, size = 20.dp) },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.card_share)) },
                        onClick = { menu = false; card = true },
                        leadingIcon = { FvIcon(R.drawable.ic_image, null, size = 20.dp) },
                    )
                }
            }
            if (card) ShareCardDialog(item) { card = false }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReaderBody(
    state: ReaderState,
    vm: ReaderViewModel,
    actions: ReaderActions,
    highlights: List<com.d4vram.feedvault.data.Highlight>,
    showHighlightList: Boolean,
    closeHighlightList: () -> Unit,
) {
    val item = state.item
    val post = item.post
    val cs = MaterialTheme.colorScheme
    val colors = categoryColors(item.hue)
    val clipboard = LocalClipboardManager.current
    val toolsEnabled = com.d4vram.feedvault.StoreCapabilities.READER_MEDIA_TOOLS
    var editingNote by rememberSaveable { mutableStateOf(false) }
    var pastingText by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // Subrayado abierto en su hoja: id y si se abre escribiendo la nota (botón ✎ de la barra).
    var editing by rememberSaveable { mutableStateOf<Pair<Long, Boolean>?>(null) }
    var cardQuote by remember { mutableStateOf<String?>(null) }
    var tapped by remember { mutableStateOf<Long?>(null) } // subrayado tocado: mini barra encima
    val positions = remember { HighlightPositions() }
    val scroll = rememberScrollState()
    var viewportTop by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val addedText = stringResource(R.string.highlight_added)
    val removedText = stringResource(R.string.highlight_removed)
    val remove: (com.d4vram.feedvault.data.Highlight) -> Unit = { h ->
        vm.deleteHighlight(h.id)
        actions.notify(removedText) { vm.restoreHighlight(h) }
    }

    Column(
        Modifier.fillMaxSize()
            .onGloballyPositioned { viewportTop = it.positionInRoot().y }
            .verticalScroll(scroll).navigationBarsPadding().padding(bottom = 32.dp),
    ) {
        when (post.status) {
            SaveStatus.PARTIAL -> if (item.missingMedia > 0) {
                Banner(
                    icon = R.drawable.ic_image_not_supported,
                    title = pluralStringResource(R.plurals.reader_missing_title, item.missingMedia, item.missingMedia),
                    body = stringResource(R.string.reader_missing_body),
                    action = stringResource(R.string.action_try_again),
                    onAction = vm::retry,
                )
            } else if (com.d4vram.feedvault.save.FailureKind.of(post.failureReason) == com.d4vram.feedvault.save.FailureKind.IMPORTED) {
                // Llegó en una lista importada: tiene el texto, faltan fotos y vídeos. Un toque los recupera.
                Banner(
                    R.drawable.ic_image_not_supported, stringResource(R.string.reader_imported_title),
                    com.d4vram.feedvault.ui.components.failureText(post.failureReason), stringResource(R.string.recover_action), vm::retry,
                )
            } else if (com.d4vram.feedvault.save.FailureKind.of(post.failureReason) == com.d4vram.feedvault.save.FailureKind.ANTIBOT) {
                // Antibot: reintentar no sirve; lo útil es pegar el texto desde el navegador.
                Banner(
                    R.drawable.ic_image_not_supported, stringResource(R.string.reader_antibot_title),
                    com.d4vram.feedvault.ui.components.failureText(post.failureReason), stringResource(R.string.reader_paste_text),
                    onAction = { pastingText = true },
                )
            } else if (com.d4vram.feedvault.save.FailureKind.of(post.failureReason)?.let { it.dead || it.fixable } == true) {
                // Parcial sin salida (página vacía, la red dijo que no): se explica por qué, aunque no falte ningún archivo.
                Banner(
                    R.drawable.ic_image_not_supported, stringResource(R.string.card_partial_short),
                    com.d4vram.feedvault.ui.components.failureText(post.failureReason), stringResource(R.string.action_try_again), vm::retry,
                ) { com.d4vram.feedvault.ui.components.FailureHint(post.failureReason, post.network, Modifier.padding(top = 4.dp)) }
            }
            SaveStatus.PENDING -> Banner(
                R.drawable.ic_downloading, stringResource(R.string.reader_saving_title), stringResource(R.string.reader_saving_body),
                stringResource(R.string.action_pause), vm::pause,
            ) { SaveProgressBar(post.id) }
            SaveStatus.FAILED -> Banner(
                R.drawable.ic_error, stringResource(R.string.card_failed_title),
                com.d4vram.feedvault.ui.components.failureText(post.failureReason), stringResource(R.string.action_try_again), vm::retry,
            ) { com.d4vram.feedvault.ui.components.FailureHint(post.failureReason, post.network, Modifier.padding(top = 4.dp)) }
            SaveStatus.OK -> Unit
        }

        // Categoría · red, y autor.
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryTab(item.hue)
                Text((item.category?.name ?: stringResource(R.string.category_unsorted)).uppercase(), style = FeedVaultText.overline, color = colors.ink)
                Text("·", style = FeedVaultText.overline, color = cs.onSurfaceVariant)
                NetworkBadge(post.network)
                post.flair?.let { FlairChip(it) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(item)
                Column {
                    Text(item.author, style = MaterialTheme.typography.titleMedium)
                    val handle = post.authorHandle?.takeIf { it != item.author }
                    val posted = post.publishedAt?.let { stringResource(R.string.reader_posted, formatDate(it)) }
                    listOfNotNull(item.community, handle, posted).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize * 13f / 12f), color = cs.onSurfaceVariant)
                    }
                }
            }
            post.goneAt?.let { com.d4vram.feedvault.ui.components.RescuedSeal(post.network, it) }
        }

        // Medios con marca «📷 N»/«🎬 N» en el texto (InlineMedia) van en su sitio; arriba, solo el resto (portada…).
        // Se mira el texto mostrado: si la traducción se come una marca, ese medio vuelve arriba en vez de perderse.
        val shownText = (vm.translator?.state?.collectAsStateWithLifecycle()?.value?.takeIf { it.showing }?.translated ?: post.text).orEmpty()
        val parts = InlineMedia.split(shownText, item.media.size)
        val inline = parts.mapNotNull { (it as? InlineMedia.Part.Media)?.index }.toSet()
        val top = item.media.filterIndexed { i, _ -> i !in inline }
        if (top.isNotEmpty()) MediaCarousel(item, top)

        // Texto: título solo si aporta algo distinto del cuerpo (páginas web del extractor genérico).
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val title = post.title?.takeIf { it.isNotBlank() && post.text?.let(Markdown::plain)?.startsWith(it.take(40)) != true }
            title?.let {
                if (toolsEnabled)
                    SelectionContainer { Text(it, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() }) }
                else Text(it, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            }
            post.text?.takeIf { it.isNotBlank() }?.let { text ->
                // «Traducir»: en el móvil, al idioma del sistema; la traducción solo vive con el lector abierto.
                val translation = vm.translator?.let { tr -> tr to tr.state.collectAsStateWithLifecycle().value }
                translation?.let { (tr, ts) ->
                    // Regenerar cambió el texto: la traducción en pantalla era del viejo.
                    androidx.compose.runtime.LaunchedEffect(text) { tr.textChanged(text) }
                    TranslateBar(text, ts, tr)
                }
                val shown = translation?.second?.takeIf { it.showing }?.translated ?: text
                for (part in parts) when (part) {
                    // Subrayar (y por tanto seleccionar el texto) en los dos flavors (D-077).
                    is InlineMedia.Part.Text ->
                        HighlightTextMenu(onPick = { quote, color, note ->
                            vm.addHighlight(quote, color) { h ->
                                if (note) editing = h.id to true
                                else actions.notify(addedText) { vm.deleteHighlight(h.id) }
                            }
                        }) {
                            SelectionContainer {
                                MarkdownText(
                                    part.text, style = MaterialTheme.typography.bodyLarge,
                                    highlights = highlights, onHighlight = { tapped = it.id }, positions = positions,
                                )
                            }
                        }
                    // El mismo visor que arriba (zoom, compartir, guardar), con un solo medio y sin márgenes propios.
                    is InlineMedia.Part.Media -> MediaCarousel(item, listOf(item.media[part.index]), Modifier)
                }
                if (toolsEnabled) OutlinedButton(onClick = {
                        // Copy the source Markdown, including headings and links, rather than the rendered plain text.
                        val whole = if (title == null) shown else "# $title\n\n$shown"
                        clipboard.setText(AnnotatedString(whole))
                }) { Text(stringResource(R.string.reader_copy_all)) }
            }
            if (title == null && post.text.isNullOrBlank()) {
                Text(post.canonicalUrl, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
            }

            if (state.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.tags.forEach { tag ->
                        Row(
                            Modifier.height(32.dp).border(1.dp, cs.outlineVariant, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("#", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            Text(tag.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                        }
                    }
                }
            }

            NoteCard(post.note) { editingNote = true }

            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(cs.surfaceContainerLow)) {
                ActionRow(R.drawable.ic_drive_file_move, stringResource(R.string.reader_move), cs.onSurface) { actions.organize(OrganizeMode.MOVE) }
                HorizontalDivider(color = cs.outlineVariant)
                ActionRow(R.drawable.ic_sell, stringResource(R.string.reader_tags), cs.onSurface) { actions.organize(OrganizeMode.TAGS) }
                HorizontalDivider(color = cs.outlineVariant)
                // Archivar: sale de Inicio y de Marea, sigue en la búsqueda y en el filtro «Archivados» (RF-14).
                ActionRow(R.drawable.ic_archive, stringResource(if (post.archived) R.string.reader_unarchive else R.string.reader_archive), cs.onSurface) {
                    vm.setArchived(!post.archived)
                }
                HorizontalDivider(color = cs.outlineVariant)
                // Historia de Instagram sin copia: no hay forma sin sesión; Consejos explica cómo traerla como archivo.
                if (com.d4vram.feedvault.StoreCapabilities.SHOW_STORY_TIP && post.status != SaveStatus.OK &&
                    com.d4vram.feedvault.ui.settings.isInstagramStory(post.canonicalUrl)
                ) {
                    ActionRow(R.drawable.ic_lightbulb, stringResource(R.string.reader_story_tip), cs.onSurface) { actions.openTips() }
                    HorizontalDivider(color = cs.outlineVariant)
                }
                // Copia incompleta sin texto (Reddit sin API): el usuario puede pegarlo desde el original.
                if (post.status == SaveStatus.PARTIAL && post.text.isNullOrBlank()) {
                    ActionRow(R.drawable.ic_notes, stringResource(R.string.reader_paste_text), cs.onSurface) { pastingText = true }
                    HorizontalDivider(color = cs.outlineVariant)
                }
                // Tuit largo que el CDN de X cortó: la captura visible lee el texto entero de x.com.
                if (post.status == SaveStatus.PARTIAL && com.d4vram.feedvault.save.PageCapture.completesText(post.network)) {
                    ActionRow(R.drawable.ic_notes, stringResource(R.string.reader_complete_from, post.network.displayName()), cs.onSurface) {
                        actions.completeFromPage(post.id, post.network, post.canonicalUrl)
                    }
                    HorizontalDivider(color = cs.outlineVariant)
                }
                // Volver a extraer en cualquier estado (también OK): el texto y su formato se ponen al día y solo se bajan
                // los medios que falten; los que ya están no se tocan. Al acabar, un chip dice qué pasó (RegenReport).
                // Reddit, Threads y Quora: sin la página visible el worker solo saca la vista previa, así que se abre la
                // captura (lo que antes era «Completar desde…»), también con el post OK.
                if (post.status != SaveStatus.PENDING && post.network != com.d4vram.feedvault.model.Network.LOCAL) {
                    ActionRow(R.drawable.ic_refresh, stringResource(R.string.reader_regenerate_media), cs.onSurface) {
                        if (com.d4vram.feedvault.save.PageCapture.supports(post.network)) actions.completeFromPage(post.id, post.network, post.canonicalUrl)
                        else vm.regenerate()
                    }
                    HorizontalDivider(color = cs.outlineVariant)
                }
                ActionRow(R.drawable.ic_open_in_new, stringResource(R.string.action_open_original), cs.onSurface) { actions.openOriginal(post.originalUrl) }
                HorizontalDivider(color = cs.outlineVariant)
                ActionRow(R.drawable.ic_delete, stringResource(R.string.action_delete_from_vault), cs.error) { confirmDelete = true }
            }

            val regen by vm.regen.collectAsStateWithLifecycle()
            // X sigue a medias tras Regenerar: el CDN solo da el recorte; el texto entero sale de «Completar desde X».
            val cutText = post.status == SaveStatus.PARTIAL && com.d4vram.feedvault.save.PageCapture.completesText(post.network)
            regen?.let {
                RegenChip(it, cutText.takeIf { _ -> it is RegenUi.Done }?.let { post.network.displayName() }) {
                    vm.dismissRegen()
                    if (cutText && it is RegenUi.Done) actions.completeFromPage(post.id, post.network, post.canonicalUrl)
                }
            }

            Text(
                stringResource(
                    R.string.reader_saved_meta,
                    formatDate(post.savedAt),
                    post.network.displayName(),
                    formatBytes(state.mediaBytes),
                    stringResource(if (item.missingMedia == 0 && post.status == SaveStatus.OK) R.string.reader_everything_offline else R.string.reader_text_only_partial),
                ),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = MaterialTheme.typography.bodySmall.fontSize * 1.5f),
                color = cs.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (editingNote) {
        TextDialog(stringResource(R.string.reader_your_note), stringResource(R.string.reader_note_placeholder), post.note, onDismiss = { editingNote = false }) {
            vm.setNote(it); editingNote = false
        }
    }
    if (pastingText) {
        TextDialog(stringResource(R.string.reader_paste_text), stringResource(R.string.reader_paste_text_hint), null, onDismiss = { pastingText = false }, noteStyle = false) {
            vm.setText(it); pastingText = false
        }
    }
    tapped?.let { id ->
        val h = highlights.firstOrNull { it.id == id }
        val y = positions.y[id]
        if (h == null || y == null) tapped = null
        else HighlightTapBar(
            h, y,
            onColor = { vm.setHighlightColor(id, it) },
            onNote = { editing = id to true },
            onRemove = { remove(h) },
            onMore = { editing = id to false },
            onDismiss = { tapped = null },
        )
    }
    editing?.let { (id, withNote) ->
        highlights.firstOrNull { it.id == id }?.let { h ->
            HighlightSheet(
                h, withNote,
                onColor = { vm.setHighlightColor(id, it) },
                onNote = { vm.setHighlightNote(id, it) },
                onCopy = { clipboard.setText(AnnotatedString(h.quote)) },
                onCard = { cardQuote = h.quote },
                onDelete = { remove(h) },
                onDismiss = { editing = null },
            )
        }
    }
    // La tarjeta para compartir con la frase subrayada como texto del post.
    cardQuote?.let { quote -> ShareCardDialog(item.copy(post = post.copy(text = quote, title = null))) { cardQuote = null } }
    if (showHighlightList && highlights.isNotEmpty()) {
        val plain = remember(post.text) { Markdown.plain(post.text.orEmpty()) }
        val ordered = remember(highlights, plain) { highlights.sortedBy { com.d4vram.feedvault.model.HighlightMatch.order(plain, it.quote) } }
        PostHighlightsSheet(
            ordered,
            onJump = { h ->
                closeHighlightList()
                positions.y[h.id]?.let { y ->
                    val margin = with(density) { 96.dp.toPx() }
                    scope.launch { scroll.animateScrollTo((scroll.value + y - viewportTop - margin).toInt().coerceAtLeast(0)) }
                }
            },
            onRemove = remove,
            onCopyAll = {
                clipboard.setText(AnnotatedString((ordered.map { it.quote } + post.originalUrl).joinToString("\n\n")))
                closeHighlightList()
            },
            onDismiss = closeHighlightList,
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(actions.back) }) { Text(stringResource(R.string.action_delete_from_vault), color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Banner(icon: Int, title: String, body: String, action: String?, onAction: () -> Unit, extra: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth().background(cs.surfaceContainerHigh, MaterialTheme.shapes.large)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = if (action == null) 12.dp else 4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(end = 8.dp)) {
            FvIcon(icon, null, tint = if (icon == R.drawable.ic_downloading) cs.primary else cs.error, size = 22.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                extra()
            }
        }
        action?.let {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onAction) { Text(it, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) }
            }
        }
    }
}

@Composable
private fun Avatar(item: PostUi) {
    val colors = categoryColors(item.hue)
    val avatar = item.post.authorAvatarPath?.let { localFile(it) }
    Box(Modifier.size(44.dp).clip(CircleShape).background(colors.tint), contentAlignment = Alignment.Center) {
        if (avatar != null && avatar.exists()) {
            AsyncImage(model = avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(initials(item.author), style = MaterialTheme.typography.titleMedium, color = colors.ink)
        }
    }
}

/** Carrusel con contador, flechas (no solo gesto: accesible), puntos y zoom. Transición «marea» de 420 ms. */
@Composable
private fun MediaCarousel(
    item: PostUi,
    media: List<Media> = item.media,
    modifier: Modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp),
) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.reader_share_media)
    val toolsEnabled = com.d4vram.feedvault.StoreCapabilities.READER_MEDIA_TOOLS
    val pager = rememberPagerState { media.size }
    val scope = rememberCoroutineScope()
    var zoomFile by remember { mutableStateOf<File?>(null) }
    val saveFile = rememberSaveAsFile()
    val colors = categoryColors(item.hue)
    val first = media.first()
    val ratio = if (first.type == MediaType.VIDEO) first.displayRatio(default = 9f / 16f).coerceAtLeast(3f / 4f) else first.displayRatio()
    fun shareMedia(file: File, type: MediaType) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: if (type == MediaType.VIDEO) "video/*" else "image/*"
        val send = Intent(Intent.ACTION_SEND).apply {
            this.type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, shareTitle))
    }

    Box(modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(20.dp))) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val m = media[page]
            val file = mediaFileOf(m)?.takeIf { it.exists() }
            Box(
                Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(colors.mediaTop, colors.mediaBottom))),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    file != null && m.type == MediaType.VIDEO -> LocalVideoPlayer(file, Modifier.fillMaxSize()) { shareMedia(file, m.type) }
                    file != null -> AsyncImage(
                        model = file, contentDescription = stringResource(R.string.reader_image_n, page + 1, media.size),
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FvIcon(R.drawable.ic_image_not_supported, null, tint = colors.placeholderInk, size = 28.dp)
                        Text(
                            stringResource(if (m.type == MediaType.VIDEO) R.string.reader_video_not_saved else R.string.reader_image_not_saved),
                            style = FeedVaultText.meta, color = colors.placeholderInk,
                        )
                    }
                }
            }
        }
        if (media.size > 1) {
            MediaPill("${pager.currentPage + 1}/${media.size}", if (toolsEnabled) Alignment.TopStart else Alignment.TopEnd, Modifier.padding(4.dp))
            if (pager.currentPage > 0) {
                FvIconButton(
                    R.drawable.ic_chevron_left, stringResource(R.string.reader_previous_image),
                    { scope.launch { pager.animateScrollToPage(pager.currentPage - 1, animationSpec = tween(Motion.CAROUSEL_MS, easing = Motion.TideEasing)) } },
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.CenterStart).padding(8.dp).background(MediaScrim, CircleShape),
                )
            }
            if (pager.currentPage < media.size - 1) {
                FvIconButton(
                    R.drawable.ic_chevron_right, stringResource(R.string.reader_next_image),
                    { scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(Motion.CAROUSEL_MS, easing = Motion.TideEasing)) } },
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp).background(MediaScrim, CircleShape),
                )
            }
        }
        val current = media.getOrNull(pager.currentPage)
        val currentFile = current?.let { mediaFileOf(it) }?.takeIf { it.exists() }
        if (toolsEnabled && current != null && currentFile != null) {
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Foto o GIF: guardar como archivo aquí. El vídeo lo tiene en el engranaje de su reproductor.
                if (current.type != MediaType.VIDEO) {
                    FvIconButton(
                        R.drawable.ic_download, stringResource(R.string.reader_media_save_file), { saveFile(currentFile) },
                        tint = Color.White, modifier = Modifier.background(MediaScrim, CircleShape),
                    )
                }
                FvIconButton(
                    R.drawable.ic_share, stringResource(R.string.reader_share_media), { shareMedia(currentFile, current.type) },
                    tint = Color.White, modifier = Modifier.background(MediaScrim, CircleShape),
                )
            }
        }
        if (current != null && current.type != MediaType.VIDEO && currentFile != null) {
            FvIconButton(
                R.drawable.ic_zoom_in, stringResource(R.string.reader_zoom_image), { zoomFile = currentFile }, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).background(MediaScrim, CircleShape),
            )
        }
    }
    if (media.size > 1) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
            repeat(media.size) { i ->
                val on = i == pager.currentPage
                Box(
                    Modifier.padding(horizontal = 3.dp).width(if (on) 18.dp else 6.dp).height(6.dp)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp)),
                )
            }
        }
    }
    zoomFile?.let { ZoomableImageDialog(it) { zoomFile = null } }
}

/** Flair de Reddit: neutro (sin el color del subreddit, como la insignia de red) y en una línea. */
@Composable
private fun FlairChip(text: String) = Text(
    text, style = FeedVaultText.networkBadge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 2.dp),
)

@Composable
private fun NoteCard(note: String?, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(cs.surfaceContainerLow, MaterialTheme.shapes.large).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.reader_your_note).uppercase(), style = FeedVaultText.overline, color = cs.onSurfaceVariant)
            Text(
                note ?: stringResource(R.string.reader_note_placeholder),
                style = FeedVaultText.note(LocalNoteFont.current),
                color = if (note == null) cs.onSurfaceVariant else cs.onSurface,
            )
        }
        FvIconButton(R.drawable.ic_edit_note, stringResource(R.string.reader_edit_note), onEdit, modifier = Modifier.padding(top = 0.dp))
    }
}

@Composable
private fun TextDialog(title: String, hint: String, initial: String?, onDismiss: () -> Unit, noteStyle: Boolean = true, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text(hint) },
                textStyle = if (noteStyle) FeedVaultText.note(LocalNoteFont.current) else MaterialTheme.typography.bodyLarge,
                maxLines = 12,
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ActionRow(icon: Int, label: String, color: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, contentColor = color, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FvIcon(icon, null, tint = if (color == MaterialTheme.colorScheme.error) color else MaterialTheme.colorScheme.onSurfaceVariant, size = 22.dp)
            Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = MaterialTheme.typography.titleMedium.fontFamily, fontSize = MaterialTheme.typography.titleMedium.fontSize * 15f / 16f, lineHeight = MaterialTheme.typography.titleSmall.lineHeight, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
        }
    }
}

/** Barra con porcentaje mientras se bajan los medios; antes de que empiece la descarga (leyendo la página) no sale nada. */
@Composable
private fun SaveProgressBar(postId: Long) {
    val progress = com.d4vram.feedvault.save.SaveProgress.byPost.collectAsState().value[postId] ?: return
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        androidx.compose.material3.LinearProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f))
        // getPercentInstance: «42 %» en español y «42%» en inglés.
        Text(
            java.text.NumberFormat.getPercentInstance().format(progress), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Qué hizo «Regenerar medios»: mientras corre, «Regenerando…»; al acabar, el resumen. Se quita al tocarlo (y, si el texto de X sigue cortado, abre «Completar desde X»). */
@Composable
private fun RegenChip(regen: RegenUi, cutOn: String?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    val text = when (regen) {
        RegenUi.Running -> stringResource(R.string.regen_running)
        // [cutOn]: el texto sigue cortado (X); tocar el chip abre «Completar desde X».
        is RegenUi.Done -> regenSummary(regen.report, res) + (cutOn?.let { "\n" + res.getString(R.string.regen_text_still_cut, it) } ?: "")
    }
    val error = (regen as? RegenUi.Done)?.report?.error != null
    androidx.compose.material3.Surface(
        onClick = onDismiss,
        shape = MaterialTheme.shapes.small,
        color = if (error) cs.errorContainer else cs.secondaryContainer,
        contentColor = if (error) cs.onErrorContainer else cs.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (regen == RegenUi.Running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else com.d4vram.feedvault.ui.components.FvIcon(R.drawable.ic_refresh, null, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** «Texto actualizado · 2 medios recuperados · 3 ya estaban (sin tocar)», o «Todo estaba al día». */
internal fun regenSummary(r: com.d4vram.feedvault.save.RegenReport, res: android.content.res.Resources): String {
    r.error?.let { return res.getString(R.string.regen_failed, it) }
    val parts = buildList {
        when {
            r.keptLongerText -> add(res.getString(R.string.regen_text_kept_longer))
            r.textChanged -> add(res.getString(R.string.regen_text_updated))
        }
        if (r.recovered > 0) add(res.getQuantityString(R.plurals.regen_recovered, r.recovered, r.recovered))
        if (r.kept > 0) add(res.getQuantityString(R.plurals.regen_kept, r.kept, r.kept))
        if (r.missing > 0) add(res.getQuantityString(R.plurals.regen_missing, r.missing, r.missing))
    }
    val changed = r.textChanged || r.keptLongerText || r.recovered > 0 || r.missing > 0
    return if (!changed) listOf(res.getString(R.string.regen_up_to_date)).plus(parts).joinToString(" · ") else parts.joinToString(" · ")
}
