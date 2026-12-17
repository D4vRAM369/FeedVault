package com.d4vram.feedvault.ui.marea

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.components.CategoryTab
import com.d4vram.feedvault.ui.components.Dot
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvChip
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.MediaCover
import com.d4vram.feedvault.ui.components.MediaPill
import com.d4vram.feedvault.ui.components.NetworkBadge
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.format.initials
import com.d4vram.feedvault.ui.organize.OrganizeMode
import com.d4vram.feedvault.ui.theme.cappedScale
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.LocalDarkTheme
import com.d4vram.feedvault.ui.theme.Motion
import com.d4vram.feedvault.ui.theme.categoryColors
import com.d4vram.feedvault.ui.theme.glow
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Lo que Marea pide fuera de sí: hojas, intents, avisos y cambiar de pestaña. */
class MareaActions(
    /** Abre el post guardado en el lector (el mismo `readerId` que Biblioteca y Buscar). */
    val open: (Long) -> Unit,
    val organize: (Long, OrganizeMode) -> Unit,
    val notifyLetGo: (undo: () -> Unit) -> Unit,
    /** Aviso «Volverá dentro de n días» con «Deshacer». */
    val notifyLater: (days: Int, undo: () -> Unit) -> Unit,
    /** «Traer otra marea» en el último post. */
    val bringMore: () -> Unit,
    val goToLibrary: () -> Unit,
)

/** Marea: un post por pantalla, deslizando hacia arriba, con la transición de 680 ms. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MareaScreen(state: MareaState?, vm: MareaViewModel, actions: MareaActions, contentPadding: PaddingValues) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(cs.surfaceContainerLowest)) {
        when {
            state == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.items.isEmpty() -> EmptyState(
                title = stringResource(R.string.marea_empty_title),
                body = stringResource(
                    when {
                        state.todayTotal > 0 -> R.string.marea_empty_category_body
                        state.narrowed -> R.string.marea_empty_settings_body
                        else -> R.string.marea_empty_body
                    },
                ),
                modifier = Modifier.align(Alignment.Center),
                discSize = 112.dp,
                discColor = cs.primaryContainer,
                discContent = cs.onPrimaryContainer,
                glyph = { FvIcon(R.drawable.ic_waves, null, size = 52.dp) },
                action = { FilledTonalButton(onClick = actions.goToLibrary) { Text(stringResource(R.string.marea_go_library)) } },
            )
            else -> {
                val items = state.items
                // Un pager por categoría: al filtrar se empieza de cero y el contador nunca dice «6 de 2».
                val pager = key(state.categoryId) { rememberPagerState(initialPage = vm.page.coerceIn(0, items.lastIndex)) { items.size } }
                val scope = rememberCoroutineScope()
                // Tras «Deshacer», el post vuelve a su sitio y la marea salta a él.
                LaunchedEffect(items) {
                    val index = vm.focusId?.let { id -> items.indexOfFirst { it.item.id == id } } ?: -1
                    if (index >= 0) {
                        vm.focusId = null
                        pager.scrollToPage(index)
                    }
                }
                LaunchedEffect(pager.currentPage, items) {
                    vm.page = pager.currentPage
                    items.getOrNull(pager.currentPage)?.let { vm.seen(it.item.id) }
                }
                VerticalPager(
                    state = pager,
                    key = { items[it].item.id },
                    flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = tween(Motion.MAREA_PAGE_MS, easing = Motion.TideEasing)),
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                    MareaPage(
                        entry = items[page],
                        isLast = page == items.lastIndex,
                        summary = state.summary,
                        vm = vm,
                        actions = actions,
                        contentPadding = contentPadding,
                        modifier = Modifier.graphicsLayer { alpha = 1f - 0.75f * offset },
                        onNext = { scope.launch { pager.animateScrollToPage(page + 1, animationSpec = tween(Motion.MAREA_PAGE_MS, easing = Motion.TideEasing)) } },
                    )
                }
                Ticks(items.size, pager.currentPage, Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
                Header(state, counter = pluralStringResource(R.plurals.marea_counter, items.size, pager.currentPage + 1, items.size), vm)
            }
        }
        if (state != null && state.items.isEmpty()) Header(state, counter = "", vm)
    }
}

@Composable
private fun Header(state: MareaState, counter: String, vm: MareaViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to cs.surfaceContainerLowest, 0.7f to cs.surfaceContainerLowest, 1f to Color.Transparent))
            .statusBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nav_marea), style = FeedVaultText.mareaTitle)
            Text(counter, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = cs.onSurfaceVariant, maxLines = 1)
        }
        if (state.categories.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FvChip(stringResource(R.string.marea_all), selected = state.categoryId == null, onClick = { vm.selectCategory(null) }, modifier = Modifier.padding(vertical = 0.dp))
                }
                items(state.categories, key = { it.id }) { cat ->
                    val colors = categoryColors(CategoryHue.fromArgb(cat.colorArgb))
                    FvChip(
                        cat.name, selected = state.categoryId == cat.id, onClick = { vm.selectCategory(cat.id) },
                        selectedContainer = colors.tint, selectedContent = colors.ink, leading = { Dot(colors.dot) },
                    )
                }
            }
        }
    }
}

/** Marcas laterales: la actual, larga y del color primario. */
@Composable
private fun Ticks(count: Int, current: Int, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            val on = i == current
            Box(
                Modifier.width(3.dp).animateContentSize(tween(400)).height(if (on) 22.dp else 6.dp)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun MareaPage(
    entry: MareaItem,
    isLast: Boolean,
    summary: MareaSummary,
    vm: MareaViewModel,
    actions: MareaActions,
    contentPadding: PaddingValues,
    modifier: Modifier,
    onNext: () -> Unit,
) {
    val item = entry.item
    val post = item.post
    val cs = MaterialTheme.colorScheme
    val colors = categoryColors(item.hue)
    val glow = (item.hue ?: CategoryHue.Unsorted).glow(LocalDarkTheme.current)
    Column(
        modifier.fillMaxSize()
            .background(Brush.radialGradient(listOf(glow, Color.Transparent), center = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY / 2, 0f), radius = 900f))
            .statusBarsPadding()
            .padding(top = 104.dp, start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (entry.yearsAgo > 0) {
            Row(
                Modifier.background(cs.tertiaryContainer, RoundedCornerShape(16.dp)).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FvIcon(R.drawable.ic_history, null, tint = cs.onTertiaryContainer, size = 18.dp)
                Text(pluralStringResource(R.plurals.marea_anniversary, entry.yearsAgo, entry.yearsAgo), style = MaterialTheme.typography.labelLarge, color = cs.onTertiaryContainer)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(colors.tint, CircleShape), contentAlignment = Alignment.Center) {
                Text(initials(item.author), style = MaterialTheme.typography.titleSmall, color = colors.ink)
            }
            Column(Modifier.weight(1f)) {
                Text(item.author, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                post.authorHandle?.takeIf { it != item.author }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (post.goneAt != null) com.d4vram.feedvault.ui.components.RescuedBadge()
            NetworkBadge(post.network)
        }
        // Declarado antes de la portada: al desplegar el texto, la portada se encoge para dejarle sitio.
        var expanded by remember(item.id) { mutableStateOf(false) }
        val cover = item.cover
        if (cover != null) {
            // Tocar la foto o el Play abre el lector: allí están el reproductor (pantalla completa, velocidad)
            // y el carrusel. Un reproductor por página del pager sonaría al deslizar y habría que liberarlo a mano.
            Box(
                (if (expanded) Modifier.height(120.dp) else Modifier.weight(1f, fill = false).heightIn(min = 140.dp, max = 360.dp)).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .clickable(onClickLabel = stringResource(R.string.marea_open_post_a11y)) { actions.open(item.id) },
            ) {
                MediaCover(cover, item.hue, modifier = Modifier.fillMaxSize().aspectRatio(1f, matchHeightConstraintsFirst = true), ratio = 1f) {
                    if (item.media.size > 1) MediaPill("1/${item.media.size}", Alignment.TopEnd)
                }
            }
        }
        // «Ver más» despliega el texto en una zona con scroll propio. El scroll anidado le da el gesto
        // primero al texto y lo que sobra al pager: deslizar cambia de post al llegar al final del texto.
        // remember(item.id): cada post empieza plegado.
        val openLabel = stringResource(R.string.marea_open_post_a11y) // fuera de semantics {} (error #71)
        var overflows by remember(item.id) { mutableStateOf(false) }
        val textScroll = rememberScrollState()
        Column(if (expanded) Modifier.weight(1f, fill = false).verticalScroll(textScroll) else Modifier) {
            // Seleccionable y copiable, como en el lector.
            SelectionContainer {
                Text(
                    item.excerpt,
                    // Ya es grande: con letra máxima se comía la pantalla y la portada quedaba en un cuadradito.
                    style = (if (cover != null) FeedVaultText.mareaTextWithMedia else FeedVaultText.mareaText).cappedScale(),
                    maxLines = if (expanded) Int.MAX_VALUE else if (cover != null) 5 else 10,
                    overflow = TextOverflow.Ellipsis,
                    // El botón solo sale si el texto se corta de verdad.
                    onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                )
            }
        }
        // «Ver más» a la izquierda (si el texto se corta) y «Ver post» a la derecha, fuera de la barra de acciones.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (overflows) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(stringResource(if (expanded) R.string.marea_show_less else R.string.marea_show_more), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(
                onClick = { actions.open(item.id) },
                contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                modifier = Modifier.semantics { contentDescription = openLabel },
            ) {
                FvIcon(R.drawable.ic_article, null, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.marea_open_post), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CategoryTab(item.hue)
            Text(item.category?.name ?: stringResource(R.string.category_unsorted), style = MaterialTheme.typography.labelLarge, color = colors.ink)
            Text("·", style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            Text(stringResource(R.string.marea_saved_on, formatDate(post.savedAt)), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        if (cover == null && !expanded) Spacer(Modifier.weight(1f))
        ActionBar(item.id, post.favorite, vm, actions)
        if (isLast) DayEnd(summary, actions.bringMore, Modifier.align(Alignment.CenterHorizontally))
        else Row(
            Modifier.align(Alignment.CenterHorizontally).heightIn(min = 28.dp).clickable(onClick = onNext).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FvIcon(R.drawable.ic_keyboard_arrow_up, null, tint = cs.onSurfaceVariant, size = 18.dp)
            Text(stringResource(R.string.marea_hint_next), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
    }
}

/** Cierre de la marea en el último post (C): «Eso es todo por hoy», el balance del día y «Traer otra marea». */
@Composable
private fun DayEnd(summary: MareaSummary, bringMore: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.marea_hint_last), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
        val parts = buildList {
            add(pluralStringResource(R.plurals.marea_summary_total, summary.total, summary.total))
            if (summary.later > 0) add(pluralStringResource(R.plurals.marea_summary_later, summary.later, summary.later))
            if (summary.letGo > 0) add(pluralStringResource(R.plurals.marea_summary_let_go, summary.letGo, summary.letGo))
        }
        Text(parts.joinToString(" · "), style = FeedVaultText.meta, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        TextButton(onClick = bringMore) { Text(stringResource(R.string.marea_more)) }
    }
}

/**
 * Barra de Marea: Favorito · Más tarde · Soltar · ⋮ (Etiquetar, Mover).
 * Con 5 botones cada uno tenía ~70 dp y «Más tarde» se cortaba con letra grande (D): 4 dejan ~85 dp.
 */
@Composable
private fun ActionBar(postId: Long, favorite: Boolean, vm: MareaViewModel, actions: MareaActions) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(horizontal = 4.dp, vertical = 6.dp)) {
        val slot = Modifier.weight(1f)
        val favLabel = stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add)
        Action(if (favorite) R.drawable.ic_favorite_fill else R.drawable.ic_favorite, stringResource(R.string.favorite), favLabel, if (favorite) cs.tertiary else cs.onSurface, slot) {
            vm.setFavorite(postId, !favorite)
        }
        // Un toque: 3 días. Mantener pulsado: menú para elegir cuándo vuelve (A).
        var pickDays by remember { mutableStateOf(false) }
        fun later(days: Int) {
            vm.later(postId, days)
            actions.notifyLater(days) { vm.undoLater(postId) }
        }
        Box(slot) {
            Action(
                R.drawable.ic_schedule, stringResource(R.string.marea_later), stringResource(R.string.marea_later_a11y), cs.onSurface, Modifier.fillMaxWidth(),
                onLongClick = { pickDays = true }, longClickLabel = stringResource(R.string.marea_later_pick),
            ) { later(MareaPicker.SNOOZE_DAYS) }
            DropdownMenu(expanded = pickDays, onDismissRequest = { pickDays = false }) {
                MareaPicker.SNOOZE_OPTIONS.forEach { days ->
                    DropdownMenuItem(text = { Text(laterLabel(days)) }, onClick = { pickDays = false; later(days) })
                }
            }
        }
        Action(R.drawable.ic_archive, stringResource(R.string.marea_let_go), stringResource(R.string.marea_let_go_a11y), cs.onSurface, slot) {
            vm.letGo(postId)
            actions.notifyLetGo { vm.undoLetGo(postId) }
        }
        var more by remember { mutableStateOf(false) }
        Box(slot) {
            Action(R.drawable.ic_more_horiz, stringResource(R.string.marea_more_actions), stringResource(R.string.marea_more_actions_a11y), cs.onSurface, Modifier.fillMaxWidth()) { more = true }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reader_tags)) },
                    leadingIcon = { FvIcon(R.drawable.ic_sell, null) },
                    onClick = { more = false; actions.organize(postId, OrganizeMode.TAGS) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reader_move)) },
                    leadingIcon = { FvIcon(R.drawable.ic_drive_file_move, null) },
                    onClick = { more = false; actions.organize(postId, OrganizeMode.MOVE) },
                )
            }
        }
    }
}

/** Texto de cada opción del menú de «Más tarde». */
@Composable
private fun laterLabel(days: Int): String = when (days) {
    1 -> stringResource(R.string.marea_later_tomorrow)
    7 -> stringResource(R.string.marea_later_week)
    30 -> stringResource(R.string.marea_later_month)
    else -> pluralStringResource(R.plurals.marea_later_in_days, days, days)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Action(
    icon: Int, label: String, a11y: String, tint: Color, modifier: Modifier,
    onLongClick: (() -> Unit)? = null, longClickLabel: String? = null, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        // combinedClickable en vez de Surface(onClick): Surface no tiene pulsación larga.
        modifier = modifier.clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = longClickLabel)
            .semantics { contentDescription = a11y },
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(48.dp).height(44.dp), contentAlignment = Alignment.Center) { FvIcon(icon, null, tint = tint) }
            // Hasta 2 líneas centradas: con letra muy grande «Más tarde» se parte en vez de cortarse.
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}

