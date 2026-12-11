package com.d4vram.feedvault.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.translate.DownloadProgress
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.translate.Languages

/** Aviso flotante «Descargando inglés → español · 12 MB de 24 MB» con su barra y «Cancelar», mientras se baja un idioma. */
@Composable
fun TranslationDownloadBanner(progress: DownloadProgress, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = cs.surfaceContainerHigh, tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FvIcon(R.drawable.ic_translate, null, tint = cs.primary, size = 20.dp)
                Column(Modifier.weight(1f)) {
                    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                    val pairs = Languages.describe(progress.pairs, locale)
                    Text(stringResource(R.string.translate_banner_title, pairs), style = MaterialTheme.typography.titleSmall)
                    if (progress.total > 0) Text(
                        stringResource(R.string.translate_banner_bytes, formatBytes(progress.done), formatBytes(progress.total)),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            }
            LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}
