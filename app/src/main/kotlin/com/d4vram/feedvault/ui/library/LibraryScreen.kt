package com.d4vram.feedvault.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.components.Dot
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvChip
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.PostActions
import com.d4vram.feedvault.ui.components.PostCard
import com.d4vram.feedvault.ui.components.PostRow
import com.d4vram.feedvault.ui.components.VaultGlyph
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.theme.cappedScale
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.categoryColors

/** Inicio / Biblioteca: rejilla escalonada o lista, con filtros. */
@Composable
fun LibraryScreen(
    container: AppContainer,
    state: LibraryState?,
    grid: Boolean,
    library: LibraryViewModel,
    actions: PostActions,
    onToggleLayout: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleArchived: () -> Unit,
    onToggleIncomplete: () -> Unit,
    onToggleRescued: () -> Unit,
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
    onHighlights: () -> Unit,
    contentPadding: PaddingValues,
    notify: (String, (() -> Unit)?) -> Unit = { _, _ -> },
) {
    val dao = container.postDao
    val highlightCountFlow = remember(container) { container.highlightDao.observeCount() }
    val highlightCount by highlightCountFlow.collectAsStateWithLifecycle(0)
    var openMove by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val currentSort by library.sortOrder.collectAsStateWithLifecycle()
    val selectionMode by library.selectionMode.collectAsStateWithLifecycle()
    val selectedIds by library.selected.collectAsStateWithLifecycle()
    val header: @Composable () -> Unit = { LibraryHeader(state, grid, currentSort, { library.setSort(it) }, onToggleLayout, onClearFilters, onToggleFavorites, onToggleArchived, onToggleIncomplete, onToggleRescued, onNetwork, onTag, onCategory, onCategories, onSettings, highlightCount, onHighlights) }
    // El inset superior va en el viewport fijo: dentro de contentPadding desaparecía al desplazar la lista.
    val scrollPadding = PaddingValues(
        top = 0.dp,
        bottom = contentPadding.calculateBottomPadding(),
    )
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        when {
        state == null -> LoadingLibrary(header, scrollPadding)
        state.total == 0 && state.archivedCount == 0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = scrollPadding) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
            item { EmptyVault() }
        }
        state.posts.isEmpty() -> LazyColumn(Modifier.fillMaxSize(), contentPadding = scrollPadding) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
            item {
                EmptyState(
                    title = stringResource(R.string.library_filter_empty),
                    body = null,
                    modifier = Modifier.fillMaxWidth(),
                    glyph = { FvIcon(R.drawable.ic_filter_alt_off, null, size = 32.dp) },
                    action = { FilledTonalButton(onClick = onClearFilters) { Text(stringResource(R.string.library_clear_filters)) } },
                )
            }
        }
        grid -> LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = 0.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp + if (selectedIds.isNotEmpty()) 72.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 12.dp,
        ) {
            item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
            items(
                state.posts, key = { it.id },
            ) { item ->
                PostCard(
                    item, actions,
                    selected = selectedIds.contains(item.id),
                    onSelect = { library.toggleSelection(item.id) },
                    onLongPress = { library.setSelectionMode(true); library.toggleSelection(item.id) },
                    selectionMode = selectionMode,
                )
            }
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = scrollPadding) {
            item(key = "header") { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
            items(state.posts, key = { it.id }) { item ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PostRow(
                    item, actions,
                    selected = selectedIds.contains(item.id),
                    onSelect = { library.toggleSelection(item.id) },
                    onLongPress = { library.setSelectionMode(true); library.toggleSelection(item.id) },
                    selectionMode = selectionMode,
                )
            }
            // Hueco para que la píldora de selección no tape el último post.
            if (selectedIds.isNotEmpty()) item { Spacer(Modifier.height(72.dp)) }
        }
    }
    if (selectedIds.isNotEmpty()) {
        SelectionBar(
            selected = selectedIds.size,
            onToggleSelectAll = { library.toggleSelectAll((state?.posts ?: emptyList()).map { it.id }) },
            onClear = { library.clearSelection() },
            onMove = { openMove = true },
            onDelete = { confirmDelete = true },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = contentPadding.calculateBottomPadding() + 12.dp),
        )
    }
    if (openMove) openMoveDialog(container, library, archivedView = state?.filters?.archivedOnly == true, notify = notify) { openMove = false }
    if (confirmDelete) {
        val count = selectedIds.size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.selection_delete_title, count, count)) },
            text = { Text(stringResource(R.string.selection_delete_body)) },
            confirmButton = {
                TextButton(onClick = { library.deleteSelected(); confirmDelete = false }) {
                    Text(stringResource(R.string.selection_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
}

@Composable
private fun LibraryHeader(
    state: LibraryState?,
    grid: Boolean,
    currentSort: LibrarySort,
    onSetSort: (LibrarySort) -> Unit,
    onToggleLayout: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleArchived: () -> Unit,
    onToggleIncomplete: () -> Unit,
    onToggleRescued: () -> Unit,
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
    highlightCount: Int,
    onHighlights: () -> Unit,
) {
    var sortOpen by remember { mutableStateOf(false) }
    Column {
        // Barra superior: marca + rejilla/lista, orden, categorías y ajustes. La selección en bulk entra con pulsación larga.
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultGlyph(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                // La marca es un logo: crece con la letra del sistema solo hasta ×1,3. Al 2,0 no cabía junto a 4 botones
                // y se cortaba en «FeedVau». El título de la pantalla («Biblioteca», debajo) sí crece sin límite.
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge.cappedScale(),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (state != null && state.total > 0) {
                FvIconButton(
                    icon = if (grid) R.drawable.ic_view_agenda else R.drawable.ic_dashboard,
                    contentDescription = stringResource(if (grid) R.string.library_show_list else R.string.library_show_grid),
                    onClick = onToggleLayout,
                )
                Box {
                    SortButton(currentSort, { onSetSort(it) }, { sortOpen = true })
                    if (sortOpen) {
                        androidx.compose.material3.DropdownMenu(
                            expanded = sortOpen,
                            onDismissRequest = { sortOpen = false },
                        ) {
                            for (s in LibrarySort.values()) {
                                val trailing: (@Composable () -> Unit)? = if (s == currentSort) {
                                    { FvIcon(R.drawable.ic_check, null, size = 18.dp) }
                                } else {
                                    null
                                }
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(stringResource(sortLabel(s))) },
                                    trailingIcon = trailing,
                                    onClick = { onSetSort(s); sortOpen = false },
                                )
                            }
                        }
                    }
                }
            }
            FvIconButton(R.drawable.ic_folder_open, stringResource(R.string.categories_title), onCategories)
            FvIconButton(R.drawable.ic_settings, stringResource(R.string.settings_title), onSettings)
        }
        Column(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.library_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
            Text(subtitle(state), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state != null && (state.total > 0 || state.archivedCount > 0)) FilterRow(state, onClearFilters, onToggleFavorites, onToggleArchived, onToggleIncomplete, onToggleRescued, onNetwork, onTag, onCategory, highlightCount, onHighlights)
    }
}

@Composable
private fun subtitle(state: LibraryState?): String = when {
    state == null -> ""
    state.total == 0 && state.archivedCount == 0 -> stringResource(R.string.library_sub_empty)
    state.filters.any -> stringResource(R.string.library_sub_filtered, state.posts.size, pluralStringResource(R.plurals.saves_count, state.total, state.total))
    else -> stringResource(R.string.library_sub_all, pluralStringResource(R.plurals.saves_count, state.total, state.total), formatBytes(state.mediaBytes))
}

@Composable
private fun FilterRow(
    state: LibraryState,
    onClearFilters: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleArchived: () -> Unit,
    onToggleIncomplete: () -> Unit,
    onToggleRescued: () -> Unit,
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
    highlightCount: Int,
    onHighlights: () -> Unit,
) {
    val f = state.filters
    val cs = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
        item {
            val check: @Composable () -> Unit = { FvIcon(R.drawable.ic_check, null, size = 18.dp) }
            FvChip(stringResource(R.string.filter_all), selected = !f.any, onClick = onClearFilters, leading = check.takeIf { !f.any })
        }
        item {
            FvChip(
                stringResource(R.string.filter_favorites), selected = f.favoritesOnly, onClick = onToggleFavorites,
                selectedContainer = cs.tertiaryContainer, selectedContent = cs.onTertiaryContainer,
                leading = { FvIcon(if (f.favoritesOnly) R.drawable.ic_favorite_fill else R.drawable.ic_favorite, null, tint = cs.tertiary, size = 18.dp) },
            )
        }
        if (state.incompleteCount > 0 || f.incompleteOnly) {
            item {
                FvChip(
                    stringResource(R.string.filter_incomplete, state.incompleteCount), selected = f.incompleteOnly, onClick = onToggleIncomplete,
                    leading = { FvIcon(R.drawable.ic_cloud_off, null, size = 18.dp) },
                )
            }
        }
        // Rescatados: solo si hay alguno (o el filtro está puesto, para poder quitarlo).
        if (state.rescuedCount > 0 || f.rescuedOnly) {
            item {
                FvChip(
                    "🛟 " + stringResource(R.string.filter_rescued, state.rescuedCount), selected = f.rescuedOnly, onClick = onToggleRescued,
                )
            }
        }
        // Subrayados: abre su pantalla (no filtra la lista). Solo si hay alguno.
        if (highlightCount > 0) {
            item {
                FvChip(
                    stringResource(R.string.filter_highlights, highlightCount), selected = false, onClick = onHighlights,
                    leading = { FvIcon(R.drawable.ic_ink_highlighter, null, size = 18.dp) },
                )
            }
        }
        if (state.archivedCount > 0 || f.archivedOnly) {
            item {
                FvChip(
                    stringResource(R.string.filter_archived), selected = f.archivedOnly, onClick = onToggleArchived,
                    leading = { FvIcon(R.drawable.ic_archive, null, size = 18.dp) },
                )
            }
        }
        if (state.networks.size > 1 || f.network != null) {
            item {
                MenuChip(
                    label = f.network?.displayName() ?: stringResource(R.string.filter_network),
                    selected = f.network != null,
                    options = listOf<Pair<String, Network?>>(stringResource(R.string.filter_any) to null) + state.networks.map { it.displayName() to it },
                    onPick = onNetwork,
                )
            }
        }
        if (state.tags.isNotEmpty()) {
            item {
                TagFilterChip(state.tags, state.tagCounts, f.tagId, onTag)
            }
        }
        items(state.categories, key = { "cat-${it.id}" }) { category ->
            val hue = CategoryHue.fromArgb(category.colorArgb)
            val colors = categoryColors(hue)
            FvChip(
                category.name, selected = f.categoryId == category.id, onClick = { onCategory(category.id) },
                selectedContainer = colors.tint, selectedContent = colors.ink,
                leading = { Dot(colors.dot) },
            )
        }
        if (state.uncategorizedCount > 0 || f.categoryId == LibraryFilters.UNCATEGORIZED) item(key = "cat-none") {
            FvChip(
                stringResource(R.string.filter_uncategorized), selected = f.categoryId == LibraryFilters.UNCATEGORIZED,
                onClick = { onCategory(LibraryFilters.UNCATEGORIZED) },
            )
        }
    }
}

/** Chip «Etiqueta»: abre una hoja con buscador y número de posts; un menú desplegable no escala con muchas etiquetas. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagFilterChip(tags: List<Tag>, counts: Map<Long, Int>, current: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FvChip(
        tags.firstOrNull { it.id == current }?.let { "#${it.name}" } ?: stringResource(R.string.filter_tag),
        selected = current != null, onClick = { open = true }, trailingCaret = true,
    )
    if (!open) return
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().removePrefix("#").trim()
    val shown = tags.filter { it.name.contains(q, ignoreCase = true) }.sortedByDescending { counts[it.id] ?: 0 }
    val pick = { id: Long? -> open = false; onPick(id) }
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            stringResource(R.string.filter_tag_title), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.replace("\n", "") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
            placeholder = { Text(stringResource(R.string.filter_tag_search), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp)) },
            leadingIcon = { FvIcon(R.drawable.ic_search, null, size = 20.dp) },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        )
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            if (q.isEmpty()) item(key = "any") { TagFilterRow(stringResource(R.string.filter_any), null, current == null) { pick(null) } }
            items(shown, key = { it.id }) { tag ->
                val n = counts[tag.id] ?: 0
                TagFilterRow("#${tag.name}", pluralStringResource(R.plurals.filter_tag_posts, n, n), tag.id == current) { pick(tag.id) }
            }
        }
    }
}

@Composable
private fun TagFilterRow(label: String, count: String?, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // `on` llega como Boolean: leer estado dentro de semantics{} en una fila reciclable ya tumbó la app (error #71).
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(if (on) cs.secondaryContainer else Color.Transparent)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RadioButton(selected = on, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

/** Chip que abre un menú (red, etiqueta): mejor que hacerlo ciclar al tocar, que obliga a adivinar. */
@Composable
private fun <T> MenuChip(label: String, selected: Boolean, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FvChip(label, selected = selected, onClick = { open = true }, trailingCaret = true)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, value) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

@Composable
private fun EmptyVault() {
    val cs = MaterialTheme.colorScheme
    EmptyState(
        title = stringResource(R.string.library_empty_title),
        body = stringResource(R.string.library_empty_body),
        modifier = Modifier.fillMaxWidth(),
        discSize = 112.dp,
        discColor = cs.primaryContainer,
        discContent = cs.onPrimaryContainer,
        glyph = { VaultGlyph(Modifier.size(64.dp), strokeWidth = 3.5f) },
        extra = {
            Column(
                Modifier.padding(top = 12.dp).fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(vertical = 8.dp),
            ) {
                listOf(
                    R.string.how_step1_title to R.string.how_step1_body,
                    R.string.how_step2_title to R.string.how_step2_body,
                    R.string.how_step3_title to R.string.how_step3_body,
                ).forEachIndexed { i, (t, d) ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(shape = CircleShape, color = cs.surfaceContainerHigh, contentColor = cs.primary, modifier = Modifier.size(32.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text("${i + 1}", style = MaterialTheme.typography.titleSmall) }
                        }
                        Column {
                            Text(stringResource(t), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(d), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        },
    )
}

/** Carga: esqueleto de dos columnas + «Abriendo tu archivo…». */
@Composable
private fun LoadingLibrary(header: @Composable () -> Unit, contentPadding: PaddingValues) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            header()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(listOf(180, 120, 150), listOf(120, 200, 100)).forEach { heights ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        heights.forEach { h ->
                            Column(
                                Modifier.fillMaxWidth().background(cs.surfaceContainerLow, MaterialTheme.shapes.large).padding(bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().height(h.dp).background(cs.surfaceContainer, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)))
                                Box(Modifier.padding(horizontal = 14.dp).width(18.dp).height(4.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(2.dp)))
                                Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(10.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(5.dp)))
                                Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth(0.7f).height(10.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(5.dp)))
                            }
                        }
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(20.dp), color = cs.surfaceContainerHigh, contentColor = cs.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = cs.primary, trackColor = cs.surfaceContainerHighest)
                Text(stringResource(R.string.library_loading), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Píldora flotante de selección: fija abajo (sobre la navegación), siempre visible al hacer scroll. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    selected: Int,
    onToggleSelectAll: () -> Unit,
    onClear: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = cs.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FvIconButton(R.drawable.ic_close, stringResource(R.string.selection_select_none), onClear)
            Text(
                pluralStringResource(R.plurals.selection_count, selected, selected),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            FvIconButton(R.drawable.ic_check, stringResource(R.string.selection_select_all), onToggleSelectAll)
            FvIconButton(R.drawable.ic_folder_open, stringResource(R.string.selection_move), onMove, tint = cs.primary)
            FvIconButton(R.drawable.ic_delete, stringResource(R.string.selection_delete), onDelete, tint = cs.error)
        }
    }
}

/** Hoja para mover varios posts a una categoría (o Sin categoría). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun openMoveDialog(
    container: AppContainer,
    library: LibraryViewModel,
    archivedView: Boolean,
    notify: (String, (() -> Unit)?) -> Unit,
    onDismiss: () -> Unit,
) {
    val dao = container.postDao
    val res = androidx.compose.ui.platform.LocalResources.current
    val unsorted = stringResource(R.string.category_unsorted)
    val categories by dao.observeCategories().collectAsStateWithLifecycle(emptyList())
    val selectedCount by library.selected.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<Long?>(null) }
    var archiveInstead by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.selection_move), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                FvIconButton(R.drawable.ic_close, stringResource(R.string.action_close), onDismiss)
            }
            LazyColumn(
                Modifier.weight(1f, fill = false).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                // El estado se lee aquí, nunca dentro de semantics {}. Una fila reciclada por la LazyColumn
                // seguía suscrita a ese estado y, al cambiarlo, Material 3 recorría un nodo suelto y cerraba la app.
                val on = picking == null && !archiveInstead
                Surface(
                    onClick = { picking = null; archiveInstead = false },
                    shape = RoundedCornerShape(16.dp),
                    color = if (on) cs.primaryContainer else Color.Transparent,
                    contentColor = if (on) cs.onPrimaryContainer else cs.onSurface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .semantics { selected = on; role = Role.RadioButton },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FvIcon(R.drawable.ic_inbox, null, tint = cs.primary, size = 22.dp)
                        Text(stringResource(R.string.category_unsorted), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        if (on) FvIcon(R.drawable.ic_check, null, size = 18.dp)
                    }
                }
                }
                items(categories, key = { it.id }) { cat ->
                    val hue = CategoryHue.fromArgb(cat.colorArgb)
                    val colors = categoryColors(hue)
                    val on = picking == cat.id
                    Surface(
                        onClick = { picking = cat.id; archiveInstead = false },
                        shape = RoundedCornerShape(16.dp),
                        color = if (on) colors.tint else Color.Transparent,
                        contentColor = if (on) colors.ink else cs.onSurface,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .semantics { selected = on; role = Role.RadioButton },
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FvIcon(cat.icon?.let { com.d4vram.feedvault.ui.components.categoryIcon(it) } ?: R.drawable.ic_folder_open, null, tint = colors.dot, size = 22.dp)
                            Text(cat.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (on) FvIcon(R.drawable.ic_check, null, size = 18.dp)
                        }
                    }
                }
                item { HorizontalDivider(color = cs.outlineVariant) }
                item {
                // Archivar no es una categoría destino: opción separada al final (archiva/desarchiva la selección).
                val on = archiveInstead
                Surface(
                    onClick = { archiveInstead = true; picking = null },
                    shape = RoundedCornerShape(16.dp),
                    color = if (on) cs.primaryContainer else Color.Transparent,
                    contentColor = if (on) cs.onPrimaryContainer else cs.onSurface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .semantics { selected = on; role = Role.RadioButton },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FvIcon(R.drawable.ic_archive, null, tint = cs.onSurfaceVariant, size = 22.dp)
                        Text(
                            stringResource(R.string.filter_archived),
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                        )
                        if (on) FvIcon(R.drawable.ic_check, null, size = 18.dp)
                    }
                }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Button(
                    onClick = {
                        val target = picking
                        val arch = archiveInstead
                        val n = selectedCount.size
                        // Aviso abajo con lo que ha pasado («3 posts movidos a Recetas»), como al mover un solo post.
                        val message = when {
                            arch && archivedView -> res.getQuantityString(R.plurals.selection_unarchived, n, n)
                            arch -> res.getQuantityString(R.plurals.selection_archived, n, n)
                            else -> res.getQuantityString(
                                R.plurals.selection_moved, n, n,
                                categories.firstOrNull { it.id == target }?.name ?: unsorted,
                            )
                        }
                        // Las acciones van en viewModelScope: siguen aunque la hoja se cierre. El aviso llega al terminar.
                        val done: (() -> Unit) -> Unit = { undo -> notify(message, undo) }
                        if (arch) library.setArchivedSelected(!archivedView, done) else library.moveSelectedTo(target, done)
                        onDismiss()
                    },
                    enabled = selectedCount.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(
                        stringResource(
                            when {
                                archiveInstead && archivedView -> R.string.action_unarchive
                                archiveInstead -> R.string.action_archive
                                else -> R.string.action_move
                            }
                        )
                    )
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

/** Botón de la cabecera para abrir el menú de orden. */
@Composable
private fun SortButton(currentSort: LibrarySort, onSetSort: (LibrarySort) -> Unit, onOpen: () -> Unit) {
    FvIconButton(
        icon = R.drawable.ic_arrow_drop_down,
        contentDescription = stringResource(R.string.library_sort),
        onClick = onOpen,
    )
}

/** Etiqueta legible de cada modo de orden. */
private fun sortLabel(s: LibrarySort): Int = when (s) {
    LibrarySort.RECENT_FIRST -> R.string.library_sort_recent
    LibrarySort.OLDEST_FIRST -> R.string.library_sort_oldest
    LibrarySort.NETWORK -> R.string.library_sort_network
    LibrarySort.FAVORITES_FIRST -> R.string.library_sort_favorites
}
