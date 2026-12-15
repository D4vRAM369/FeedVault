package com.d4vram.feedvault.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.data.canRemoveCopy
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.theme.FeedVaultText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TrashScreen(container: AppContainer, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val vault = container.vaultRepository
    val flow = remember(container) { container.postDao.observeTrash() }
    val trash by flow.collectAsStateWithLifecycle(initialValue = null)
    val posts = trash.orEmpty()
    val sizes by produceState<Map<Long, Long>>(emptyMap(), posts) {
        value = posts.associate { it.post.id to vault.mediaBytes(it.post.id) }
    }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    val chosen = posts.filter { it.post.id in selected }
    var purging by remember { mutableStateOf(emptyList<Long>()) }
    var customizing by remember { mutableStateOf<PostWithMedia?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun runAction(action: suspend () -> Boolean) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                failed = !action()
                selected = emptySet()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    BackHandler(enabled = busy || selected.isNotEmpty()) { if (!busy) selected = emptySet() }
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), { if (!busy) onBack() }, tint = cs.onSurface)
            Text(stringResource(R.string.trash_title), style = MaterialTheme.typography.titleLarge)
        }
        if (busy || trash == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text(stringResource(R.string.trash_error), Modifier.padding(horizontal = 20.dp), color = cs.error)
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (posts.isNotEmpty() && posts.all { it.post.id in sizes }) {
                        Text(formatBytes(posts.sumOf { sizes[it.post.id] ?: 0L }), style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(stringResource(R.string.trash_summary), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    if (trash != null && posts.isEmpty()) Text(stringResource(R.string.trash_empty), style = MaterialTheme.typography.titleMedium)
                    if (posts.isNotEmpty()) {
                        val all = chosen.size == posts.size
                        TextButton(onClick = { selected = if (all) emptySet() else posts.map { it.post.id }.toSet() }, enabled = !busy) {
                            Text(stringResource(if (all) R.string.selection_select_none else R.string.selection_select_all))
                        }
                    }
                }
            }
            items(posts, key = { it.post.id }) { item ->
                val post = item.post
                val checked = post.id in selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .toggleable(checked, enabled = !busy, role = Role.Checkbox) {
                            selected = if (it) selected + post.id else selected - post.id
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked, onCheckedChange = null, enabled = !busy)
                    Column(Modifier.weight(1f)) {
                        Text(item.trashLabel(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(post.network.displayName(), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                    }
                    sizes[post.id]?.let { Text(formatBytes(it), style = MaterialTheme.typography.labelMedium, color = cs.primary) }
                }
            }
        }
        if (posts.isNotEmpty() && !busy) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                if (chosen.isNotEmpty()) {
                    Button(onClick = { runAction { chosen.forEach { vault.restore(it.post.id) }; true } }, modifier = Modifier.fillMaxWidth()) {
                        Text(pluralStringResource(R.plurals.trash_restore, chosen.size, chosen.size))
                    }
                    val one = chosen.singleOrNull()
                    if (one != null && one.post.network != Network.LOCAL && one.media.any { it.canRemoveCopy() }) {
                        TextButton(onClick = { customizing = one }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.trash_choose))
                        }
                    }
                }
                // Se confirma exactamente el conjunto mostrado aunque llegue otro post durante el diálogo.
                TextButton(onClick = { purging = chosen.ifEmpty { posts }.map { it.post.id } }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (chosen.isEmpty()) R.string.trash_empty_action else R.string.trash_purge), color = cs.error)
                }
            }
        }
    }
    if (purging.isNotEmpty()) {
        val ids = purging
        AlertDialog(
            onDismissRequest = { purging = emptyList() },
            title = { Text(pluralStringResource(R.plurals.trash_confirm, ids.size, ids.size)) },
            text = { Text(stringResource(R.string.trash_loss)) },
            confirmButton = {
                TextButton(onClick = {
                    purging = emptyList()
                    runAction { ids.count { vault.purge(it) } == ids.size }
                }) { Text(stringResource(R.string.trash_purge), color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { purging = emptyList() }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    customizing?.let { item ->
        RestoreOptions(item, onDismiss = { customizing = null }) { videos, images ->
            customizing = null
            runAction { container.restoreFromTrash(item.post.id, videos, images) }
        }
    }
}

private fun PostWithMedia.trashLabel() =
    listOf(post.title, post.text, post.authorName, post.originalUrl).firstOrNull { !it.isNullOrBlank() }.orEmpty().trim()

@Composable
private fun RestoreOptions(item: PostWithMedia, onDismiss: () -> Unit, restore: (Boolean, Boolean) -> Unit) {
    val copies = item.media.filter { it.canRemoveCopy() }
    var videos by remember { mutableStateOf(true) }
    var images by remember { mutableStateOf(true) }
    val dropping = !videos || !images
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trash_choose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(item.trashLabel(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.trash_kept), Modifier.padding(vertical = 8.dp))
                if (copies.any { it.type == MediaType.VIDEO }) KeepOption(R.string.trash_videos, videos) { videos = it }
                if (copies.any { it.type != MediaType.VIDEO }) KeepOption(R.string.trash_images, images) { images = it }
                if (dropping) Text(stringResource(R.string.trash_media_loss), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { restore(videos, images) }) {
                Text(stringResource(if (dropping) R.string.trash_restore_remove else R.string.trash_restore_full))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun KeepOption(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(stringResource(label))
    }
}
