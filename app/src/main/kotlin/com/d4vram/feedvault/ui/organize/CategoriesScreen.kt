package com.d4vram.feedvault.ui.organize

import android.graphics.Color.HSVToColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.ui.components.CATEGORY_ICONS
import com.d4vram.feedvault.ui.components.CATEGORY_ICON_GROUPS
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.categoryIcon
import com.d4vram.feedvault.ui.library.LibraryFilters
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Categorías y etiquetas. Lee Room directamente (como las hojas): toda la lógica que merece test vive en
 * [com.d4vram.feedvault.data.OrganizeRepository]. Las flechas siguen disponibles como alternativa accesible.
 */
@Composable
fun CategoriesScreen(container: AppContainer, onBack: () -> Unit, notify: (String) -> Unit, onOpen: (Long) -> Unit = {}, onOpenArchived: () -> Unit = {}) {
    val dao = container.postDao
    val repo = container.organizeRepository
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var tagsTab by rememberSaveable { mutableStateOf(false) }
    /** Categoría en edición: null cerrada, id null = nueva. */
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var sharing by remember { mutableStateOf<Long?>(null) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    var purging by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Tag?>(null) }
    var deletingTag by remember { mutableStateOf<Tag?>(null) }
    val drag = remember {
        DragState(
            commit = { id, steps -> scope.launch { repo.moveCategory(id, steps) } },
            // Mantener pulsada y soltar sin mover: preguntar si se elimina (moviendo, la misma pulsación reordena).
            onHold = { id -> deleting = id },
        )
    }
    val categories by dao.observeCategories().collectAsStateWithLifecycle(null)
    val catCounts by dao.observeCategoryCounts().collectAsStateWithLifecycle(emptyList())
    val tags by dao.observeTags().collectAsStateWithLifecycle(emptyList())
    val tagCounts by dao.observeTagCounts().collectAsStateWithLifecycle(emptyList())
    val archivedCount by dao.observeArchivedCount().collectAsStateWithLifecycle(0)
    val deleted = stringResource(R.string.categories_deleted)
    val purgedText = stringResource(R.string.uncategorized_deleted, "%d")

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
                                onDelete = { deleting = cat.id },
                                onOpen = { onOpen(cat.id) },
                                // El asa (⠿) arrastra al instante; mantener pulsada la fila sigue funcionando como atajo.
                                handleModifier = Modifier.pointerInput(cat.id) {
                                    detectVerticalDragGestures(
                                        onDragStart = { drag.start(cat.id) },
                                        onVerticalDrag = { change, dy -> change.consume(); drag.move(dy) },
                                        onDragEnd = { drag.end() },
                                        onDragCancel = { drag.cancel() },
                                    )
                                },
                                modifier = Modifier
                                    .zIndex(if (drag.id == cat.id) 1f else 0f)
                                    .offset { IntOffset(0, if (drag.id == cat.id) drag.offset.roundToInt() else 0) }
                                    .animateItem()
                                    .onSizeChanged { drag.rowHeight = it.height }
                                    .pointerInput(cat.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { drag.start(cat.id, byHold = true) },
                                            onDrag = { change, amount -> change.consume(); drag.move(amount.y) },
                                            onDragEnd = { drag.end() },
                                            onDragCancel = { drag.cancel() },
                                        )
                                    },
                            )
                        }
                        // «Sin categoría» no es una categoría de verdad (posts con categoryId nulo): siempre al final,
                        // sin mover ni editar; tocarla abre esos posts en Inicio y la papelera los borra.
                        item(key = "none") {
                            val n = catCounts.firstOrNull { it.categoryId == null }?.n ?: 0
                            UncategorizedRow(n, onOpen = { onOpen(LibraryFilters.UNCATEGORIZED) }, onDelete = { purging = true })
                        }
                        // «Archivados» tampoco es una categoría de verdad (posts apartados desde Marea o el lector):
                        // fila sutil y separada al final; tocarla abre la biblioteca solo con los archivados.
                        if (archivedCount > 0) item(key = "archived") {
                            ArchivedRow(archivedCount, onOpen = onOpenArchived)
                        }
                    }
                }
            } else {
                TagCloud(tags, tagCounts.associate { it.tagId to it.n }, onTap = { renaming = it }, onHold = { deletingTag = it })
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
            onSave = { name, colorArgb, icon ->
                scope.launch { repo.saveCategory(target.category?.id, name, colorArgb, icon) }
                editing = null
            },
            onDelete = {
                deleting = target.category?.id
                editing = null
            },
            onShare = {
                sharing = target.category?.id
                editing = null
            },
        )
    }
    categories?.firstOrNull { it.id == deleting }?.let { cat ->
        val n = catCounts.firstOrNull { it.categoryId == cat.id }?.n ?: 0
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.categories_delete_title)) },
            text = { Text(pluralStringResource(R.plurals.categories_delete_body, n, cat.name, n)) },
            confirmButton = {
                TextButton(onClick = { scope.launch { repo.deleteCategory(cat.id); notify(deleted) }; deleting = null }) {
                    Text(stringResource(R.string.action_delete), color = cs.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (purging) {
        val n = catCounts.firstOrNull { it.categoryId == null }?.n ?: 0
        AlertDialog(
            onDismissRequest = { purging = false },
            title = { Text(pluralStringResource(R.plurals.uncategorized_delete_title, n, n)) },
            text = { Text(stringResource(R.string.uncategorized_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    purging = false
                    scope.launch {
                        val ids = dao.uncategorizedIds()
                        ids.forEach { container.vaultRepository.trash(it) }
                        notify(purgedText.replace("%d", ids.size.toString()))
                    }
                }) { Text(stringResource(R.string.action_delete_from_vault), color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { purging = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    sharing?.let { id -> com.d4vram.feedvault.ui.settings.ExportCategoriesSheet(container, preselected = id, onDismiss = { sharing = null }) }
    deletingTag?.let { tag ->
        val n = tagCounts.firstOrNull { it.tagId == tag.id }?.n ?: 0
        val tagDeleted = stringResource(R.string.tags_deleted, tag.name)
        DeleteTagDialog(
            tag, posts = n,
            onDismiss = { deletingTag = null },
            onConfirm = { scope.launch { repo.deleteTag(tag.id); notify(tagDeleted) }; deletingTag = null },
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

/** Arrastre de una fila: lo comparten el asa (inmediato) y la pulsación larga en la fila. */
private class DragState(private val commit: (id: Long, steps: Int) -> Unit, private val onHold: (id: Long) -> Unit = {}) {
    var id by mutableStateOf<Long?>(null)
    var offset by mutableFloatStateOf(0f)
    /** Recorrido total del dedo en px: distingue «mantener y soltar» de «arrastrar y volver al sitio». */
    private var travelled = 0f
    private var byHold = false
    /** Altura medida de la fila en px (todas miden igual: nombre a una línea). */
    var rowHeight = 1
    fun start(catId: Long, byHold: Boolean = false) { id = catId; offset = 0f; travelled = 0f; this.byHold = byHold }
    fun move(dy: Float) { offset += dy; travelled += abs(dy) }
    fun end() {
        val catId = id ?: return
        // Un solo movimiento: `reordered` acepta saltos de n puestos y los recorta a los bordes.
        val steps = (offset / rowHeight).roundToInt()
        if (steps != 0) commit(catId, steps)
        else if (byHold && travelled < rowHeight / 4f) onHold(catId) // pulsación larga de la fila sin mover; el asa nunca
        cancel()
    }
    fun cancel() { id = null; offset = 0f }
}

@Composable
private fun UncategorizedRow(count: Int, onOpen: () -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClick = onOpen).padding(start = 76.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Sangría de 76 dp = asa (32) + flechas (40) + 4: el icono queda alineado con los de las categorías.
        Box(Modifier.padding(end = 12.dp).size(40.dp).background(cs.surfaceVariant, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            FvIcon(R.drawable.ic_folder_open, null, tint = cs.onSurfaceVariant, size = 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.filter_uncategorized), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.categories_count, count, count), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        if (count > 0) FvIconButton(R.drawable.ic_delete, stringResource(R.string.uncategorized_delete), onDelete, tint = cs.onSurfaceVariant)
        FvIconButton(R.drawable.ic_chevron_right, stringResource(R.string.uncategorized_open), onOpen, tint = cs.onSurfaceVariant)
    }
}

/** Fila de archivados: pseudocategoría sutil al final de Categorías (sin mover, editar ni borrar en bulk). */
@Composable
private fun ArchivedRow(count: Int, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClick = onOpen).padding(start = 76.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Misma sangría y tono apagado que «Sin categoría»: separada, pero sin competir con las categorías.
        Box(Modifier.padding(end = 12.dp).size(40.dp).background(cs.surfaceVariant, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            FvIcon(R.drawable.ic_archive, null, tint = cs.onSurfaceVariant, size = 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.filter_archived), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.categories_count, count, count), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        FvIconButton(R.drawable.ic_chevron_right, stringResource(R.string.archived_open), onOpen, tint = cs.onSurfaceVariant)
    }
}

@Composable
private fun CategoryRow(cat: Category, count: Int, first: Boolean, last: Boolean, onMove: (Int) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onOpen: () -> Unit, handleModifier: Modifier, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val colors = categoryColors(CategoryHue.fromArgb(cat.colorArgb))
    Row(modifier.fillMaxWidth().heightIn(min = 72.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // Zona táctil de 32×72 dp alrededor del icono de 20 dp: fácil de coger con el pulgar.
        Box(handleModifier.size(width = 32.dp, height = 72.dp), contentAlignment = Alignment.Center) {
            FvIcon(R.drawable.ic_drag_indicator, stringResource(R.string.categories_drag, cat.name), tint = cs.onSurfaceVariant, size = 20.dp)
        }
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
        FvIconButton(R.drawable.ic_delete, stringResource(R.string.categories_delete, cat.name), onDelete, tint = cs.onSurfaceVariant)
        FvIconButton(R.drawable.ic_edit, stringResource(R.string.categories_edit, cat.name), onEdit)
        // Abrir la biblioteca filtrada por esta categoría (como «Sin categoría»/«Archivados»; sin clic en la fila: choca con el arrastre).
        FvIconButton(R.drawable.ic_chevron_right, stringResource(R.string.categories_open, cat.name), onOpen, tint = cs.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun TagCloud(tags: List<Tag>, counts: Map<Long, Int>, onTap: (Tag) -> Unit, onHold: (Tag) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val renameLabel = stringResource(R.string.tags_rename_title)
    val deleteLabel = stringResource(R.string.action_delete)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Text(
            stringResource(if (tags.isEmpty()) R.string.sheet_tags_empty else R.string.tags_hint),
            style = FeedVaultText.meta, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { tag ->
                // Toque: renombrar o fusionar. Pulsación larga: borrar (con confirmación).
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    // Alto MÍNIMO, no fijo: con letra grande del sistema el texto no cabía en 36 dp y las filas se pisaban.
                    modifier = Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(
                        onClickLabel = renameLabel, onLongClickLabel = deleteLabel,
                        onLongClick = { onHold(tag) }, onClick = { onTap(tag) },
                    ),
                ) {
                    Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun EditCategorySheet(category: Category?, onDismiss: () -> Unit, onSave: (String, Int, String?) -> Unit, onDelete: () -> Unit, onShare: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var name by rememberSaveable { mutableStateOf(category?.name ?: "") }
    var colorArgb by rememberSaveable { mutableStateOf(category?.colorArgb ?: CategoryHue.Tide.seedArgb) }
    val hue = CategoryHue.fromArgb(colorArgb)
    var icon by rememberSaveable { mutableStateOf(category?.icon?.takeIf { i -> CATEGORY_ICONS.any { it.first == i } }) }
    val suggestion = suggestedIcon(name)
    var showHex by rememberSaveable { mutableStateOf(false) }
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
                    icon?.let { FvIcon(categoryIcon(it), null, tint = colors.ink, size = 26.dp) }
                }
                OutlinedTextField(name, { name = it.replace("\n", "") }, singleLine = true, label = { Text(stringResource(R.string.categories_name)) }, modifier = Modifier.weight(1f))
            }
            if (icon == null && suggestion != null) {
                TextButton(onClick = { icon = suggestion.first }) {
                    FvIcon(suggestion.second, null, tint = colors.ink, size = 20.dp)
                    Text(stringResource(R.string.categories_icon_suggestion, stringResource(suggestion.third)))
                }
            }
            Section(stringResource(R.string.categories_color)) {
                val customColorHint = stringResource(R.string.categories_custom_color_hint)
                // El color personalizado va dentro de la rejilla, como último círculo: suelto debajo dejaba un hueco.
                Grid(CategoryHue.entries, trailing = {
                    Surface(
                        onClick = { showHex = true },
                        shape = CircleShape,
                        color = Color(colorArgb),
                        modifier = Modifier.size(48.dp).border(3.dp, cs.onSurface, CircleShape).semantics {
                            contentDescription = customColorHint
                        },
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(3.dp).size(17.dp)
                                    .background(Color.Black.copy(alpha = .38f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { FvIcon(R.drawable.ic_edit, null, tint = Color.White, size = 11.dp) }
                        }
                    }
                }) { h ->
                    val on = h == hue
                    val c = categoryColors(h)
                    val hueLabel = stringResource(h.label)
                    Box(
                        Modifier.size(48.dp).semantics { selected = on; role = Role.RadioButton; contentDescription = hueLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(onClick = { colorArgb = h.seedArgb }, shape = CircleShape, color = c.dot, modifier = Modifier.size(36.dp).then(if (on) Modifier.border(3.dp, cs.onSurface, CircleShape) else Modifier)) {
                            if (on) Box(contentAlignment = Alignment.Center) { FvIcon(R.drawable.ic_check, null, tint = Color.White, size = 20.dp) }
                        }
                    }
                }
            }
            Section(stringResource(R.string.categories_icon)) {
                Surface(shape = MaterialTheme.shapes.large, color = cs.surfaceContainer) {
                    // Un subtítulo y una rejilla por tema (CATEGORY_ICON_GROUPS): con 70+ iconos, una sola rejilla no se lee.
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CATEGORY_ICON_GROUPS.forEach { (titleRes, keys) ->
                            Text(
                                stringResource(titleRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, top = 8.dp).semantics { heading() },
                            )
                            Grid(keys.mapNotNull { k -> CATEGORY_ICONS.firstOrNull { it.first == k } }) { (key, res, labelRes) ->
                                val on = key == icon
                                val iconLabel = stringResource(labelRes)
                                Surface(
                                    onClick = { icon = key },
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (on) colors.tint else Color.Transparent,
                                    contentColor = if (on) colors.ink else cs.onSurfaceVariant,
                                    modifier = Modifier.size(48.dp).semantics { selected = on; role = Role.RadioButton; contentDescription = iconLabel },
                                ) { Box(contentAlignment = Alignment.Center) { FvIcon(res, null) } }
                            }
                        }
                    }
                }
            }
            if (category != null) {
                OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth()) {
                    FvIcon(R.drawable.ic_share, null, size = 20.dp)
                    Text(
                        stringResource(R.string.categories_share, category.name),
                        modifier = Modifier.padding(start = 8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (category != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_delete), color = cs.error) }
                }
                Button(onClick = { onSave(name, colorArgb, icon) }, enabled = name.isNotBlank(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
    if (showHex) HexColorDialog(colorArgb, onDismiss = { showHex = false }) { selected -> colorArgb = selected; showHex = false }
}

private fun suggestedIcon(name: String): Triple<String, Int, Int>? {
    val text = name.lowercase()
    val key = when {
        listOf("viaj", "travel", "ruta", "trip").any(text::contains) -> "sailing"
        listOf("recet", "cocin", "food", "comida").any(text::contains) -> "skillet"
        listOf("música", "musica", "music", "canción", "cancion").any(text::contains) -> "music_note"
        listOf("juego", "gaming", "game").any(text::contains) -> "gamepad"
        listOf("trabajo", "work", "empleo").any(text::contains) -> "terminal"
        listOf("libro", "lectura", "read", "book").any(text::contains) -> "menu_book"
        listOf("idea", "ideas", "inspir").any(text::contains) -> "lightbulb"
        listOf("salud", "health", "médic", "medic").any(text::contains) -> "favorite"
        listOf("serie", "tv", "anime").any(text::contains) -> "tv"
        listOf("ordenador", "computer", "pc").any(text::contains) -> "computer"
        listOf("móvil", "movil", "phone", "android", "iphone").any(text::contains) -> "smartphone"
        listOf("hardware", "chip").any(text::contains) -> "memory"
        listOf("electrón", "electron", "arduino").any(text::contains) -> "developer_board"
        listOf("psico", "psych").any(text::contains) -> "psychology"
        listOf("histor").any(text::contains) -> "history_edu"
        listOf("medita", "yoga", "mindful").any(text::contains) -> "self_improvement"
        listOf("meme", "humor", "comedy", "chiste").any(text::contains) -> "theater_comedy"
        listOf("evento", "event").any(text::contains) -> "event"
        listOf("niñ", "peque", "kids", "bebé", "bebe").any(text::contains) -> "child_care"
        listOf("cohete", "rocket", "nasa").any(text::contains) -> "rocket_launch"
        listOf("espacio", "space", "astro").any(text::contains) -> "planet"
        else -> null
    }
    return CATEGORY_ICONS.firstOrNull { it.first == key }
}

@Composable
private fun HexColorDialog(colorArgb: Int, onDismiss: () -> Unit, onSelected: (Int) -> Unit) {
    var value by rememberSaveable { mutableStateOf("#${colorArgb.toUInt().toString(16).takeLast(6).uppercase()}") }
    var selectedArgb by rememberSaveable { mutableStateOf(colorArgb) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.categories_custom_color)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Canvas(Modifier.size(176.dp).pointerInput(Unit) {
                    fun select(point: Offset) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val dx = point.x - center.x
                        val dy = point.y - center.y
                        val degrees = (Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat() + 360f) % 360f
                        val saturation = (kotlin.math.sqrt((dx * dx + dy * dy).toDouble()) / (minOf(size.width, size.height) / 2f)).toFloat().coerceIn(.25f, 1f)
                        val picked = HSVToColor(floatArrayOf(degrees, saturation, .95f))
                        selectedArgb = picked
                        value = "#${picked.toUInt().toString(16).takeLast(6).uppercase()}"
                    }
                    detectDragGestures(
                        onDragStart = ::select,
                        onDrag = { change, _ -> change.consume(); select(change.position) },
                        onDragEnd = {}, onDragCancel = {},
                    )
                }) {
                    drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value,
                        { next ->
                            value = next
                            runCatching { android.graphics.Color.parseColor(next) }.onSuccess { selectedArgb = it }
                        },
                        singleLine = true,
                        label = { Text(stringResource(R.string.categories_hex)) },
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(44.dp).background(Color(selectedArgb), CircleShape).border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSelected(selectedArgb) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Las celdas mantienen su área táctil y saltan de fila cuando falta espacio. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Grid(
    items: List<T>,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null, // celda extra al final, en la misma rejilla (p. ej. el color personalizado)
    cell: @Composable (T) -> Unit,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { cell(it) }
        trailing?.invoke()
    }
}
