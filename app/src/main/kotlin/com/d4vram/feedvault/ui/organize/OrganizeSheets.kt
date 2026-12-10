package com.d4vram.feedvault.ui.organize

import androidx.compose.foundation.border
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
                    TagToggles(
                        tags = tags,
                        selected = mine.map { it.id }.toSet(),
                        onToggle = { tag, on -> scope.launch { repo.setTagged(postId, tag.id, on) } },
                        onCreate = { name -> scope.launch { repo.createTag(name, postId) } },
                    )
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

/** Chips alternables y un campo para crear una etiqueta nueva (se pone al post al crearla). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagToggles(tags: List<Tag>, selected: Set<Long>, onToggle: (Tag, Boolean) -> Unit, onCreate: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var draft by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tags.isEmpty()) {
            Text(stringResource(R.string.sheet_tags_empty), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        }
        FlowRow(
            // Relleno DENTRO del scroll: sin él, el borde de la primera y la última fila quedaba cortado por el recorte del scroll.
            Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tags.forEach { tag ->
                val on = tag.id in selected
                Surface(
                    onClick = { onToggle(tag, !on) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (on) cs.secondaryContainer else Color.Transparent,
                    contentColor = if (on) cs.onSecondaryContainer else cs.onSurface,
                    modifier = Modifier.height(40.dp)
                        .semantics { this.selected = on; role = Role.Checkbox }
                        .then(if (on) Modifier else Modifier.border(1.dp, cs.outlineVariant, RoundedCornerShape(16.dp))),
                ) {
                    Row(Modifier.padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FvIcon(if (on) R.drawable.ic_check else R.drawable.ic_add, null, size = 18.dp)
                        Text("#${tag.name}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        val submit = { if (draft.isNotBlank()) { onCreate(draft); draft = "" } }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.replace("\n", "") },
            label = { Text(stringResource(R.string.sheet_tags_new)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            trailingIcon = { if (draft.isNotBlank()) FvIconButton(R.drawable.ic_add, stringResource(R.string.sheet_tags_create), submit) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

