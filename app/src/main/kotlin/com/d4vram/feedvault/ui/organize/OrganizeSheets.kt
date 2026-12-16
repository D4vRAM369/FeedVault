package com.d4vram.feedvault.ui.organize

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.categoryIcon
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlinx.coroutines.launch

/** Qué hoja de organizar está abierta y para qué post. */
enum class OrganizeMode { MOVE, TAGS }

/**
 * Hojas «Mover a categoría» y «Etiquetas» de un post, desde Marea o el lector. Leen Room directamente
 * (sin ViewModel propio: viven lo que dura la hoja). [onMoved] avisa con el nombre de la categoría
 * (null = «Sin ordenar») para el snackbar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeSheet(
    container: AppContainer,
    postId: Long,
    mode: OrganizeMode,
    onDismiss: () -> Unit,
    onMoved: (String?) -> Unit = {},
) {
    val dao = container.postDao
    val repo = container.organizeRepository
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (mode == OrganizeMode.MOVE) R.string.sheet_move_title else R.string.sheet_tags_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                FvIconButton(R.drawable.ic_close, stringResource(R.string.action_close), onDismiss)
            }
            when (mode) {
                OrganizeMode.MOVE -> {
                    val categories by dao.observeCategories().collectAsStateWithLifecycle(emptyList())
                    val post by dao.observeWithMedia(postId).collectAsStateWithLifecycle(null)
                    var creating by rememberSaveable { mutableStateOf(false) }
                    MoveGrid(categories, post?.post?.categoryId, onCreate = { creating = true }) { cat ->
                        scope.launch {
                            repo.moveTo(postId, cat?.id)
                            onMoved(cat?.name)
                            onDismiss()
                        }
                    }
                    if (creating) {
                        CreateCategoryDialog(
                            onDismiss = { creating = false },
                            onCreate = { name ->
                                scope.launch {
                                    val id = repo.saveCategory(null, name, CategoryHue.Tide.seedArgb, "menu_book")
                                    if (id != null) {
                                        repo.moveTo(postId, id)
                                        onMoved(name.trim())
                                        onDismiss()
                                    }
                                }
                            },
                        )
                    }
                }
                OrganizeMode.TAGS -> {
                    val tags by dao.observeTags().collectAsStateWithLifecycle(emptyList())
                    val mine by dao.observeTagsFor(postId).collectAsStateWithLifecycle(emptyList())
                    val counts by dao.observeTagCounts().collectAsStateWithLifecycle(emptyList())
                    var deleting by remember { mutableStateOf<Tag?>(null) }
                    TagToggles(
                        tags = tags,
                        selected = mine.map { it.id }.toSet(),
                        onToggle = { tag, on -> scope.launch { repo.setTagged(postId, tag.id, on) } },
                        onCreate = { name -> scope.launch { repo.createTag(name, postId) } },
                        onHold = { deleting = it },
                    )
                    deleting?.let { tag ->
                        DeleteTagDialog(
                            tag, posts = counts.firstOrNull { it.tagId == tag.id }?.n ?: 0,
                            onDismiss = { deleting = null },
                            onConfirm = { scope.launch { repo.deleteTag(tag.id) }; deleting = null },
                        )
                    }
                }
            }
        }
    }
}

/** Rejilla de dos columnas: «Sin ordenar» y las categorías, la actual marcada. */
@Composable
private fun MoveGrid(categories: List<Category>, current: Long?, onCreate: () -> Unit, onPick: (Category?) -> Unit) {
    val options: List<Category?> = listOf(null) + categories
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { cat ->
                    val on = cat?.id == current
                    val hue = cat?.let { CategoryHue.fromArgb(it.colorArgb) }
                    val colors = categoryColors(hue)
                    Surface(
                        onClick = { onPick(cat) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (on) colors.tint else Color.Transparent,
                        contentColor = if (on) colors.ink else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                            .semantics { selected = on; role = Role.RadioButton }
                            .then(if (on) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FvIcon(if (cat == null) R.drawable.ic_inbox else categoryIcon(cat.icon), null, tint = colors.dot, size = 22.dp)
                            Text(
                                cat?.name ?: stringResource(R.string.category_unsorted),
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (on) FvIcon(R.drawable.ic_check, null, size = 18.dp)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            FvIcon(R.drawable.ic_add, null, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.sheet_category_new))
        }
    }
}

@Composable
private fun CreateCategoryDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.categories_new)) },
        text = { OutlinedTextField(name, { name = it.replace("\n", "") }, singleLine = true, label = { Text(stringResource(R.string.categories_name)) }) },
        confirmButton = { Button(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Un campo que busca y crea; sin texto, las del post y las recientes (la nueva se pone al post al crearla). */
@Composable
private fun TagToggles(tags: List<Tag>, selected: Set<Long>, onToggle: (Tag, Boolean) -> Unit, onCreate: (String) -> Unit, onHold: (Tag) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var draft by rememberSaveable { mutableStateOf("") }
    val query = draft.trim().removePrefix("#").trim() // «#cine» y «cine» son lo mismo
    val submit = { if (query.isNotEmpty()) { onCreate(query); draft = "" } }
    // bodyLarge es la serif de lectura: en un campo de interfaz va la sans.
    val fieldText = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp)
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Un solo campo busca y crea: con muchas etiquetas, escribir dos letras es más rápido que recorrer chips.
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.replace("\n", "") },
            textStyle = fieldText,
            placeholder = { Text(stringResource(R.string.sheet_tags_search), style = fieldText) },
            leadingIcon = { FvIcon(R.drawable.ic_search, null, size = 20.dp) },
            trailingIcon = { if (draft.isNotEmpty()) FvIconButton(R.drawable.ic_close, stringResource(R.string.sheet_tags_clear), { draft = "" }) },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (tagMatches(tags, query).exact == null) submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        // Sin tope fijo: la hoja crece hasta la pantalla y solo entonces hace scroll. Relleno DENTRO del scroll para no cortar la última fila.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isNotEmpty()) {
                val found = tagMatches(tags, query)
                if (found.exact == null) {
                    Surface(
                        onClick = submit,
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surface,
                        contentColor = cs.primary,
                        modifier = Modifier.fillMaxWidth().height(56.dp).border(1.dp, cs.primary, RoundedCornerShape(16.dp)),
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FvIcon(R.drawable.ic_add, null, size = 20.dp)
                            Text(stringResource(R.string.sheet_tags_create_named, query), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (found.list.isNotEmpty()) {
                    TagSection(stringResource(R.string.sheet_tags_matches))
                    TagChips(found.list, selected, onToggle, onHold)
                }
            } else {
                if (tags.isEmpty()) {
                    Text(stringResource(R.string.sheet_tags_empty), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                }
                val mine = tags.filter { it.id in selected }
                if (mine.isNotEmpty()) {
                    TagSection(stringResource(R.string.sheet_tags_on_post, mine.size))
                    TagChips(mine, selected, onToggle, onHold)
                }
                // ponytail: «recientes» = las últimas creadas (id autoincremental); sin columna de último uso en Tag.
                val recent = tags.filter { it.id !in selected }.sortedByDescending { it.id }.take(RECENT_TAGS)
                if (recent.isNotEmpty()) {
                    TagSection(stringResource(R.string.sheet_tags_recent))
                    TagChips(recent, selected, onToggle, onHold)
                }
                val hidden = tags.size - mine.size - recent.size
                if (hidden > 0) {
                    Text(
                        pluralStringResource(R.plurals.sheet_tags_more, hidden, hidden),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

private const val RECENT_TAGS = 8

/** Confirmación de borrar una etiqueta (la usan la hoja del post y Categorías y etiquetas). Los posts no se tocan. */
@Composable
internal fun DeleteTagDialog(tag: Tag, posts: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_delete_title, tag.name)) },
        text = { Text(if (posts == 0) stringResource(R.string.tags_delete_body_unused) else pluralStringResource(R.plurals.tags_delete_body, posts, posts)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Resultado de buscar en la hoja: las que contienen el texto y, si existe, la que se llama exactamente así. */
internal data class TagMatches(val list: List<Tag>, val exact: Tag?)

/** Búsqueda sin distinguir mayúsculas, como la columna NOCASE de Tag: las que empiezan por el texto van primero. */
internal fun tagMatches(tags: List<Tag>, query: String): TagMatches {
    val q = query.trim().removePrefix("#").trim()
    if (q.isEmpty()) return TagMatches(emptyList(), null)
    val list = tags.filter { it.name.contains(q, ignoreCase = true) }
        .sortedWith(compareBy<Tag> { !it.name.startsWith(q, ignoreCase = true) }.thenBy { it.name.lowercase() })
    return TagMatches(list, list.firstOrNull { it.name.equals(q, ignoreCase = true) })
}

@Composable
private fun TagSection(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp).semantics { heading() },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun TagChips(tags: List<Tag>, selected: Set<Long>, onToggle: (Tag, Boolean) -> Unit, onHold: (Tag) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val deleteLabel = stringResource(R.string.action_delete)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { tag ->
            val on = tag.id in selected
            // Toque: poner o quitar en este post. Pulsación larga: borrar la etiqueta de todo (con confirmación).
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (on) cs.secondaryContainer else Color.Transparent,
                contentColor = if (on) cs.onSecondaryContainer else cs.onSurface,
                border = if (on) null else BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(16.dp))
                    .combinedClickable(role = Role.Checkbox, onLongClickLabel = deleteLabel, onLongClick = { onHold(tag) }) { onToggle(tag, !on) }
                    .semantics { this.selected = on },
            ) {
                Row(Modifier.padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FvIcon(if (on) R.drawable.ic_check else R.drawable.ic_add, null, size = 18.dp)
                    Text("#${tag.name}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

