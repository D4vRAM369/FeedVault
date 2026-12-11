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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.translate.LangPair
import com.d4vram.feedvault.translate.PIVOT
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.reader.languageName
import kotlinx.coroutines.launch

/**
 * Ajustes → Traducción: qué idiomas hay en el móvil, cuánto ocupan y borrarlos. Se vuelven a bajar solos
 * (el del móvil) o al traducir (el resto).
 */
@Composable
fun TranslationScreen(container: AppContainer, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val translation = container.translation
    val scope = rememberCoroutineScope()
    val installed by translation.store.installed.collectAsStateWithLifecycle()
    val running by translation.running.collectAsStateWithLifecycle(null)
    val target by produceState<String?>(null) { value = translation.deviceTarget() }
    // Versiones nuevas en Mozilla de lo instalado (el catálogo se refresca cada 7 días). Se recalcula al
    // cambiar lo instalado: al terminar de actualizar, el aviso desaparece.
    val updates by produceState(emptyMap<LangPair, com.d4vram.feedvault.translate.ModelEntry>(), installed) { value = translation.updates() }
    val sizes by produceState(emptyMap<LangPair, Long>(), installed) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { installed.associateWith(translation.store::sizeOnDisk) }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.translate_settings_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.translate_settings_body), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            target?.let { code ->
                Text(stringResource(R.string.translate_settings_device, languageName(code)), style = MaterialTheme.typography.titleSmall)
                val pair = LangPair(PIVOT, code)
                if (code != PIVOT && pair !in installed && running == null) {
                    OutlinedButton(onClick = { translation.download(listOf(pair)) }) {
                        Text(stringResource(R.string.translate_settings_download, languageName(code)))
                    }
                }
            }
            running?.let { p ->
                Text(stringResource(R.string.translate_downloading), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { translation.cancel(p.pairs) }) { Text(stringResource(R.string.action_cancel)) }
            }

            if (updates.isNotEmpty() && running == null) {
                Surface(color = cs.primaryContainer, shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.translate_updates_notice, formatBytes(updates.values.sumOf { it.downloadBytes })),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer,
                        )
                        TextButton(onClick = { translation.download(updates.keys.toList()) }) { Text(stringResource(R.string.translate_update_all)) }
                    }
                }
            }

            Text(stringResource(R.string.translate_settings_new_languages), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)

            SectionLabel(R.string.translate_settings_installed)
            if (installed.isEmpty()) Text(stringResource(R.string.translate_settings_none), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            installed.sortedBy { it.key }.forEach { pair ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${languageName(pair.from)} → ${languageName(pair.to)}", style = MaterialTheme.typography.titleSmall)
                        sizes[pair]?.let { Text(formatBytes(it), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
                        updates[pair]?.let { Text(stringResource(R.string.translate_update_available, it.version), style = MaterialTheme.typography.bodySmall, color = cs.primary) }
                    }
                    updates[pair]?.takeIf { running == null }?.let { TextButton(onClick = { translation.download(listOf(pair)) }) { Text(stringResource(R.string.translate_update)) } }
                    FvIconButton(R.drawable.ic_delete, stringResource(R.string.action_delete), { scope.launch { translation.delete(pair) } }, tint = cs.onSurfaceVariant)
                }
            }
            Text(stringResource(R.string.translate_settings_privacy), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
