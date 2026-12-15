package com.d4vram.feedvault.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.*
import com.d4vram.feedvault.save.BulkRegenerate
import com.d4vram.feedvault.save.Compress
import com.d4vram.feedvault.save.ExtractWorker
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private suspend fun AppContainer.mediaBusy(ids: Set<Long>) = withContext(Dispatchers.IO) {
    val work = listOf(Compress.WORK_NAME, BulkRegenerate.WORK_NAME) + ids.map(ExtractWorker::workName)
    work.any { name -> workManager.getWorkInfosForUniqueWork(name).get().any { !it.state.isFinished } }
}

internal suspend fun AppContainer.restoreFromTrash(postId: Long, keepVideos: Boolean, keepImages: Boolean): Boolean =
    withContext(Dispatchers.IO) {
        if (mediaBusy(setOf(postId))) return@withContext false
        val copies = postDao.mediaFor(postId).filter {
            if (it.type == MediaType.VIDEO) !keepVideos else !keepImages
        }.mapNotNull(storageCleanup::copy)
        if (storageCleanup.remove(copies, fromTrash = true) != copies.sumOf { it.bytes }) return@withContext false
        vaultRepository.restore(postId)
        true
    }

@Composable
internal fun StorageScreen(container: AppContainer, onBack: () -> Unit, onCompress: () -> Unit, onTrash: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val cleaner = container.storageCleanup
    val count by container.postDao.observeCount().collectAsStateWithLifecycle(0)
    var plan by remember { mutableStateOf<CleanupPlan?>(null) }
    var storage by remember { mutableStateOf<StorageBreakdown?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var videos by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var confirmTemps by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Int?>(null) }
    var recovered by remember { mutableLongStateOf(0L) }
    val groups = plan?.groups.orEmpty().filter { it.video == videos }
    val chosen = groups.filter { it.post.id in selected }.flatMap { it.copies }
    val temp = plan?.temporary.orEmpty()
    val tempBytes = temp.sumOf { it.bytes }
    val bytes = chosen.sumOf { it.bytes }

    LaunchedEffect(refresh) {
        try {
            storage = container.vaultRepository.storage(context.getDatabasePath("feedvault.db"))
            plan = cleaner.scan()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { result = R.string.clean_error }
    }
    androidx.activity.compose.BackHandler(enabled = busy) {}
    Column(Modifier.fillMaxSize().background(cs.surface).safeDrawingPadding()) {
        Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), { if (!busy) onBack() })
            Text(stringResource(R.string.clean_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (!busy) FvIconButton(R.drawable.ic_refresh, stringResource(R.string.clean_refresh), {
                selected = emptySet()
                result = null
                plan = null
                refresh++
            })
        }
        if (busy || (plan == null && result == null)) LinearProgressIndicator(Modifier.fillMaxWidth())
        result?.let { Text(stringResource(it, formatBytes(recovered)), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = cs.primary) }
        LazyColumn(Modifier.weight(1f)) {
            item {
                storage?.let { StorageBlock(it, count) }
                NavRow(R.drawable.ic_delete, stringResource(R.string.trash_title), stringResource(R.string.trash_summary), enabled = !busy, onClick = onTrash)
                NavRow(R.drawable.ic_movie, stringResource(R.string.compress_title), stringResource(R.string.settings_compress_body), enabled = !busy, onClick = onCompress)
                NavRow(R.drawable.ic_history, stringResource(R.string.clean_temp, formatBytes(tempBytes)), stringResource(R.string.clean_temp_body), enabled = !busy && tempBytes > 0) { confirmTemps = true }
                SectionLabel(R.string.clean_copies)
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.clean_help), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (video in listOf(true, false)) {
                            FilterChip(selected = video == videos, enabled = !busy, onClick = {
                                if (video != videos) { videos = video; selected = emptySet() }
                            }, label = { Text(stringResource(if (video) R.string.clean_videos else R.string.clean_images)) })
                        }
                    }
                    if (plan != null && groups.isEmpty()) Text(stringResource(R.string.clean_empty))
                    if (groups.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                        selected = if (selected.size == groups.size) emptySet() else groups.map { it.post.id }.toSet()
                    }) { Text(stringResource(if (selected.size == groups.size) R.string.compress_select_none else R.string.compress_select_all)) }
                }
            }
            items(groups, key = { it.post.id }) { group ->
                val post = group.post
                val checked = post.id in selected
                Row(Modifier.fillMaxWidth().toggleable(checked, enabled = !busy, role = Role.Checkbox) {
                    selected = if (it) selected + post.id else selected - post.id
                }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Checkbox(checked, onCheckedChange = null)
                    Column(Modifier.weight(1f)) {
                        Text(post.title?.takeIf { it.isNotBlank() } ?: post.text?.takeIf { it.isNotBlank() } ?: post.originalUrl,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(listOfNotNull(post.network.displayName(), post.authorName, if (post.favorite) stringResource(R.string.favorite) else null).joinToString(" · "),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Text(formatBytes(group.bytes), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (bytes > 0) Button(onClick = { confirmTemps = false }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.clean_free, formatBytes(bytes)))
        }
    }
    confirmTemps?.let { temps ->
        val requested = if (temps) tempBytes else bytes
        AlertDialog(onDismissRequest = { confirmTemps = null },
            title = { Text(stringResource(R.string.clean_free, formatBytes(requested))) },
            text = { Text(stringResource(when {
                temps -> R.string.clean_temp_body
                videos -> R.string.clean_confirm_videos
                else -> R.string.clean_confirm_images
            })) },
            dismissButton = { TextButton(onClick = { confirmTemps = null }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = { TextButton(onClick = {
                confirmTemps = null
                busy = true
                scope.launch {
                    try {
                        if (container.mediaBusy(selected)) {
                            result = R.string.clean_busy
                        } else {
                            val freed = if (temps) cleaner.clearTemporary(temp) else cleaner.remove(chosen)
                            recovered = freed
                            result = if (freed == requested) R.string.clean_done else R.string.clean_partial
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { result = R.string.clean_error }
                    finally {
                        busy = false
                        selected = emptySet()
                        plan = null
                        refresh++
                    }
                }
            }) { Text(stringResource(R.string.action_delete), color = cs.error) } },
        )
    }
}
