package com.d4vram.feedvault.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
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
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.categoryColors

/** Inicio / Biblioteca: rejilla escalonada o lista, con filtros. */
@Composable
fun LibraryScreen(
    state: LibraryState?,
    grid: Boolean,
    actions: PostActions,
    onToggleLayout: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleArchived: () -> Unit,
    onToggleIncomplete: () -> Unit,
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
    contentPadding: PaddingValues,
) {
    val header: @Composable () -> Unit = { LibraryHeader(state, grid, onToggleLayout, onClearFilters, onToggleFavorites, onToggleArchived, onToggleIncomplete, onNetwork, onTag, onCategory, onCategories, onSettings) }
    when {
        state == null -> LoadingLibrary(header, contentPadding)
        state.total == 0 && state.archivedCount == 0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
            item { EmptyVault() }
        }
        state.posts.isEmpty() -> LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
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
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 12.dp,
        ) {
            item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
            items(state.posts, key = { it.id }) { PostCard(it, actions) }
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            item(key = "header") { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
            items(state.posts, key = { it.id }) { item ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PostRow(item, actions)
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    state: LibraryState?,
    grid: Boolean,
    onToggleLayout: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleArchived: () -> Unit,
    onToggleIncomplete: () -> Unit,
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
) {
    Column {
        // Barra superior: marca + rejilla/lista, categorías y ajustes.
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultGlyph(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            }
            if (state != null && state.total > 0) {
                FvIconButton(
                    icon = if (grid) R.drawable.ic_view_agenda else R.drawable.ic_dashboard,
                    contentDescription = stringResource(if (grid) R.string.library_show_list else R.string.library_show_grid),
                    onClick = onToggleLayout,
                )
            }
            FvIconButton(R.drawable.ic_folder_open, stringResource(R.string.categories_title), onCategories)
            FvIconButton(R.drawable.ic_settings, stringResource(R.string.settings_title), onSettings)
        }
        Column(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.library_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
            Text(subtitle(state), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state != null && (state.total > 0 || state.archivedCount > 0)) FilterRow(state, onClearFilters, onToggleFavorites, onToggleArchived, onToggleIncomplete, onNetwork, onTag, onCategory)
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
    onNetwork: (Network?) -> Unit,
    onTag: (Long?) -> Unit,
    onCategory: (Long) -> Unit,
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
                MenuChip(
                    label = state.tags.firstOrNull { it.id == f.tagId }?.let { "#${it.name}" } ?: stringResource(R.string.filter_tag),
                    selected = f.tagId != null,
                    options = listOf<Pair<String, Long?>>(stringResource(R.string.filter_any) to null) + state.tags.map { "#${it.name}" to it.id },
                    onPick = onTag,
                )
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
