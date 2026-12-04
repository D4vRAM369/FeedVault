package com.d4vram.feedvault.ui.organize

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.ui.components.CATEGORY_ICONS
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.categoryIcon
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlinx.coroutines.launch

/**
 * Categorías y etiquetas. Lee Room directamente (como las hojas): toda la lógica que merece test vive en
 * [com.d4vram.feedvault.data.OrganizeRepository]. Reordenar con flechas en vez de arrastrar: ver 08_DECISIONES.
 */
@Composable
fun CategoriesScreen(container: AppContainer, onBack: () -> Unit, notify: (String) -> Unit) {
    val dao = container.postDao
    val repo = container.organizeRepository
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var tagsTab by rememberSaveable { mutableStateOf(false) }
    /** Categoría en edición: null cerrada, id null = nueva. */
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var renaming by remember { mutableStateOf<Tag?>(null) }
    val categories by dao.observeCategories().collectAsStateWithLifecycle(null)
    val catCounts by dao.observeCategoryCounts().collectAsStateWithLifecycle(emptyList())
    val tags by dao.observeTags().collectAsStateWithLifecycle(emptyList())
    val tagCounts by dao.observeTagCounts().collectAsStateWithLifecycle(emptyList())
    val deleted = stringResource(R.string.categories_deleted)

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
                Text(stringResource(R.string.categories_title), style = MaterialTheme.typography.titleLarge)
            }
            PrimaryTabRow(selectedTabIndex = if (tagsTab) 1 else 0, containerColor = cs.surface) {
                Tab(!tagsTab, { tagsTab = false }, text = { Text(stringResource(R.string.categories_tab_categories)) })
                Tab(tagsTab, { tagsTab = true }, text = { Text(stringResource(R.string.categories_tab_tags)) })
            }
            if (!tagsTab) {
                val list = categories
                when {
                    list == null -> Unit
                    list.isEmpty() -> EmptyState(
                        title = stringResource(R.string.categories_empty_title),
                        body = stringResource(R.string.categories_empty_body),
                        modifier = Modifier.fillMaxWidth(),
                        discSize = 96.dp, discColor = cs.primaryContainer, discContent = cs.onPrimaryContainer,
                        glyph = { FvIcon(R.drawable.ic_folder_open, null, size = 44.dp) },
                    )
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        item {
                            Text(stringResource(R.string.categories_hint), style = FeedVaultText.meta, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
                        }
                        itemsIndexed(list, key = { _, c -> c.id }) { i, cat ->
                            val n = catCounts.firstOrNull { it.categoryId == cat.id }?.n ?: 0
                            CategoryRow(
                                cat, n, first = i == 0, last = i == list.lastIndex,
                                onMove = { delta -> scope.launch { repo.moveCategory(cat.id, delta) } },
                                onEdit = { editing = EditTarget(cat) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            } else {
                TagCloud(tags, tagCounts.associate { it.tagId to it.n }, onTap = { renaming = it })
            }
        }
        if (!tagsTab) {
            ExtendedFloatingActionButton(
                onClick = { editing = EditTarget(null) },
                icon = { FvIcon(R.drawable.ic_add, null) },
                text = { Text(stringResource(R.string.categories_new)) },
                containerColor = cs.primaryContainer, contentColor = cs.onPrimaryContainer,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
            )
        }
    }

    editing?.let { target ->
        EditCategorySheet(
            target.category,
            onDismiss = { editing = null },
            onSave = { name, hue, icon ->
                scope.launch { repo.saveCategory(target.category?.id, name, hue.seedArgb, icon) }
                editing = null
            },
            onDelete = {
                target.category?.let { scope.launch { repo.deleteCategory(it.id); notify(deleted) } }
                editing = null
            },
        )
    }
    renaming?.let { tag ->
        TagDialog(
            tag, others = tags.filter { it.id != tag.id },
            onDismiss = { renaming = null },
            onRename = { name -> scope.launch { repo.renameTag(tag.id, name) }; renaming = null },
            onMerge = { into -> scope.launch { repo.mergeTags(tag.id, into.id) }; renaming = null },
        )
    }
}

private class EditTarget(val category: Category?)

@Composable
private fun CategoryRow(cat: Category, count: Int, first: Boolean, last: Boolean, onMove: (Int) -> Unit, onEdit: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val colors = categoryColors(CategoryHue.fromArgb(cat.colorArgb))
    Row(modifier.fillMaxWidth().heightIn(min = 72.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // ponytail: flechas en vez de arrastrar; arrastre con reorderable si se echa de menos.
        Column {
            FvIconButton(R.drawable.ic_arrow_upward, stringResource(R.string.categories_move_up, cat.name), { onMove(-1) }, Modifier.size(40.dp), tint = if (first) cs.outlineVariant else cs.onSurfaceVariant)
            FvIconButton(R.drawable.ic_arrow_downward, stringResource(R.string.categories_move_down, cat.name), { onMove(1) }, Modifier.size(40.dp), tint = if (last) cs.outlineVariant else cs.onSurfaceVariant)
        }
        Box(Modifier.padding(start = 4.dp, end = 12.dp).size(40.dp).background(colors.tint, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            FvIcon(categoryIcon(cat.icon), null, tint = colors.ink, size = 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(cat.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.categories_count, count, count), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        FvIconButton(R.drawable.ic_edit, stringResource(R.string.categories_edit, cat.name), onEdit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagCloud(tags: List<Tag>, counts: Map<Long, Int>, onTap: (Tag) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Text(
            stringResource(if (tags.isEmpty()) R.string.sheet_tags_empty else R.string.tags_hint),
            style = FeedVaultText.meta, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { tag ->
                Surface(
                    onClick = { onTap(tag) },
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Transparent,
                    modifier = Modifier.height(36.dp).border(1.dp, cs.outlineVariant, RoundedCornerShape(18.dp)),
                ) {
                    Row(Modifier.padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("#${tag.name}", style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.heightIn(min = 22.dp).background(cs.surfaceContainerHigh, CircleShape).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                            Text("${counts[tag.id] ?: 0}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Renombrar (si el nombre ya existe, se fusionan) o fusionar en otra etiqueta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagDialog(tag: Tag, others: List<Tag>, onDismiss: () -> Unit, onRename: (String) -> Unit, onMerge: (Tag) -> Unit) {
    var name by rememberSaveable(tag.id) { mutableStateOf(tag.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.replace("\n", "") }, singleLine = true, label = { Text(stringResource(R.string.categories_name)) })
                if (others.isNotEmpty()) {
                    Text(stringResource(R.string.tags_merge_into), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        others.forEach { other ->
                            Surface(
                                onClick = { onMerge(other) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Transparent,
                                modifier = Modifier.height(36.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                            ) {
                                Row(Modifier.padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FvIcon(R.drawable.ic_call_merge, null, size = 18.dp)
                                    Text("#${other.name}", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Hoja de editar o crear categoría: nombre, 12 colores, 12 iconos, borrar y guardar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditCategorySheet(category: Category?, onDismiss: () -> Unit, onSave: (String, CategoryHue, String) -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var name by rememberSaveable { mutableStateOf(category?.name ?: "") }
    var hue by rememberSaveable { mutableStateOf(category?.let { CategoryHue.fromArgb(it.colorArgb) } ?: CategoryHue.Tide) }
    var icon by rememberSaveable { mutableStateOf(category?.icon?.takeIf { i -> CATEGORY_ICONS.any { it.first == i } } ?: CATEGORY_ICONS.first().first) }
    val colors = categoryColors(hue)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (category == null) R.string.categories_new else R.string.categories_edit_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                FvIconButton(R.drawable.ic_close, stringResource(R.string.action_close), onDismiss)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).background(colors.tint, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    FvIcon(categoryIcon(icon), null, tint = colors.ink, size = 26.dp)
                }
                OutlinedTextField(name, { name = it.replace("\n", "") }, singleLine = true, label = { Text(stringResource(R.string.categories_name)) }, modifier = Modifier.weight(1f))
            }
            Section(stringResource(R.string.categories_color)) {
                Grid(CategoryHue.entries) { h ->
                    val on = h == hue
                    val c = categoryColors(h)
                    val hueLabel = stringResource(h.label)
                    Box(
                        Modifier.size(48.dp).semantics { selected = on; role = Role.RadioButton; contentDescription = hueLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(onClick = { hue = h }, shape = CircleShape, color = c.dot, modifier = Modifier.size(36.dp).then(if (on) Modifier.border(3.dp, cs.onSurface, CircleShape) else Modifier)) {
                            if (on) Box(contentAlignment = Alignment.Center) { FvIcon(R.drawable.ic_check, null, tint = Color.White, size = 20.dp) }
                        }
                    }
                }
            }
            Section(stringResource(R.string.categories_icon)) {
                Grid(CATEGORY_ICONS) { (key, res, labelRes) ->
                    val on = key == icon
                    val iconLabel = stringResource(labelRes)
                    Surface(
                        onClick = { icon = key },
                        shape = RoundedCornerShape(14.dp),
                        color = if (on) colors.tint else Color.Transparent,
                        contentColor = if (on) colors.ink else cs.onSurfaceVariant,
                        modifier = Modifier.size(48.dp).semantics { selected = on; role = Role.RadioButton; contentDescription = iconLabel },
                    ) { Box(contentAlignment = Alignment.Center) { FvIcon(res, null) } }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (category != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = cs.error) }
                Box(Modifier.weight(1f))
                Button(onClick = { onSave(name, hue, icon) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Seis por fila, repartidos a lo ancho. */
@Composable
private fun <T> Grid(items: List<T>, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { Box(Modifier.width(48.dp)) { cell(it) } }
            }
        }
    }
}
