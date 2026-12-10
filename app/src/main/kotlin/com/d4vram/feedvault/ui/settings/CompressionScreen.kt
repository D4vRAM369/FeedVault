package com.d4vram.feedvault.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.CompressionSettings
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.CompressionItem
import com.d4vram.feedvault.save.Compress
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.theme.FeedVaultText

/**
 * Ajustes → Compresión: como un limpiador de archivos. Primero se ve la lista (nada se toca), luego se elige
 * y se comprime en segundo plano (cadena «compress»). Comprimir nunca borra el post: el vídeo pasa a HEVC.
 */
@Composable
fun CompressionScreen(container: AppContainer, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val compressor = container.videoCompressor
    val hevc = remember { compressor.hevcSupported() }
    val works by container.workManager.getWorkInfosForUniqueWorkFlow(Compress.WORK_NAME).collectAsStateWithLifecycle(emptyList())
    val running = works.any { !it.state.isFinished }
    // «2 de 5 · 43 %»: lo publica CompressWorker con setProgress mientras trabaja.
    val live = works.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING }?.progress
    val livePost = live?.getLong(Compress.KEY_POST_ID, -1L)?.takeIf { it >= 0 }
    val liveIndex = live?.getInt(Compress.KEY_INDEX, 1) ?: 1
    val liveTotal = live?.getInt(Compress.KEY_TOTAL, 1) ?: 1
    val livePercent = live?.getInt(Compress.KEY_PERCENT, 0) ?: 0
    val doneLinks = works.count { it.state.isFinished }
    // Se recalcula al terminar cada eslabón: la fila del post comprimido pasa a «ya comprimido».
    val items by produceState<List<CompressionItem>?>(null, doneLinks) {
        value = container.vaultRepository.compressionCandidates(compressor::isCompressible)
    }
    val storage by produceState<com.d4vram.feedvault.data.StorageBreakdown?>(null, doneLinks) {
        value = container.vaultRepository.storage(context.getDatabasePath("feedvault.db"))
    }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    val pending = items.orEmpty().filterNot { it.done }
    val chosen = pending.filter { it.postId in selected }
    val chosenSaving = chosen.sumOf { it.videoBytes - it.estimated }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.compress_title), style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    storage?.let {
                        Text(stringResource(R.string.compress_used, formatBytes(it.total), formatBytes(it.video)), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        stringResource(R.string.compress_could_free, formatBytes(pending.sumOf { it.videoBytes - it.estimated })),
                        style = FeedVaultText.meta, color = cs.onSurfaceVariant,
                    )
                    if (!hevc) Text(stringResource(R.string.compress_unsupported), style = FeedVaultText.meta, color = cs.error)
                }
            }
            item { NewVideosBlock(container) }
            item { SectionLabel(R.string.compress_saved_videos) }
            when {
                items == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
                items!!.isEmpty() -> item {
                    Text(stringResource(R.string.compress_empty), Modifier.padding(horizontal = 20.dp), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                }
                else -> {
                    if (pending.isNotEmpty() && hevc && !running) item {
                        TextButton(
                            onClick = { selected = if (chosen.size == pending.size) emptySet() else pending.map { it.postId }.toSet() },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) { Text(stringResource(if (chosen.size == pending.size) R.string.compress_select_none else R.string.compress_select_all)) }
                    }
                    items(items!!, key = { it.postId }) { item ->
                        CompressionRow(item, checked = item.postId in selected, enabled = hevc && !running, percent = livePercent.takeIf { item.postId == livePost }) { on ->
                            selected = if (on) selected + item.postId else selected - item.postId
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            if (running) {
                if (livePost != null) {
                    val overall = com.d4vram.feedvault.save.CompressionMath.overall(liveIndex, liveTotal, livePercent / 100f)
                    Text(stringResource(R.string.compress_progress, liveIndex, liveTotal, livePercent), style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(progress = { overall }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp))
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp)) // en cola, aún sin datos
                }
                OutlinedButton(onClick = { Compress.cancel(container.workManager, context) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.compress_cancel))
                }
            } else {
                Button(
                    onClick = { Compress.enqueue(container.workManager, chosen.map { it.postId }); selected = emptySet() },
                    enabled = hevc && chosen.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (chosen.isEmpty()) stringResource(R.string.compress_pick)
                        else pluralStringResource(R.plurals.compress_action, chosen.size, chosen.size, formatBytes(chosenSaving)),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompressionRow(item: CompressionItem, checked: Boolean, enabled: Boolean, percent: Int?, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val active = enabled && !item.done
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .toggleable(checked && !item.done, enabled = active, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .alpha(if (item.done) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked && !item.done, onCheckedChange = null, enabled = active)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title ?: item.network.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.network.displayName(), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        if (percent != null) {
            // El que se está comprimiendo ahora: porcentaje en vez de tamaños.
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(java.text.NumberFormat.getPercentInstance().format(percent / 100f), style = MaterialTheme.typography.labelMedium, color = cs.primary)
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.width(72.dp))
            }
            return@Row
        }
        Text(
            if (item.done) stringResource(if (item.notWorthIt) R.string.compress_row_not_worth else R.string.compress_row_done, formatBytes(item.videoBytes))
            else stringResource(R.string.compress_row, formatBytes(item.videoBytes), formatBytes(item.estimated)),
            style = MaterialTheme.typography.labelMedium, color = if (item.done) cs.onSurfaceVariant else cs.primary,
        )
    }
}

/** Calidad máxima de lo que baja yt-dlp y «comprimir al guardar» (apagado por defecto). */
@Composable
private fun NewVideosBlock(container: AppContainer) {
    val settings = container.settings
    val compression by settings.compression.collectAsStateWithLifecycle()
    SectionLabel(R.string.compress_new_videos)
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.compress_max_quality), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            CompressionSettings.HEIGHTS.forEachIndexed { i, h ->
                SegmentedButton(
                    selected = compression.maxHeight == h,
                    onClick = { settings.setCompression(compression.copy(maxHeight = h)) },
                    shape = SegmentedButtonDefaults.itemShape(i, CompressionSettings.HEIGHTS.size),
                ) { Text("${h}p") }
            }
        }
        Text(stringResource(R.string.compress_max_quality_body), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SwitchRow(
        R.string.compress_on_save, stringResource(R.string.compress_on_save_body),
        checked = compression.onSave, enabled = remember { container.videoCompressor.hevcSupported() },
    ) { settings.setCompression(compression.copy(onSave = it)) }
}
