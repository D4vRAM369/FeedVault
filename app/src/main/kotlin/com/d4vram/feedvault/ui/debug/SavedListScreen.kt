package com.d4vram.feedvault.ui.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.data.SaveStatus

/**
 * Lista PROVISIONAL para comprobar el guardado en el móvil. No es diseño: la sustituye
 * la biblioteca de la fase 4, construida sobre el contrato visual de la fase 3.
 * Estado y red se muestran con el nombre del enum a propósito (es depuración, no texto de UI).
 */
@Composable
fun SavedListScreen(posts: List<PostWithMedia>, onRetry: (Long) -> Unit, contentPadding: PaddingValues) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        items(posts, key = { it.post.id }) { (post, media) ->
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${post.status} · ${post.network} · ${media.size}", style = MaterialTheme.typography.labelMedium)
                    Text(
                        post.title ?: post.text ?: post.canonicalUrl,
                        style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    post.failureReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
                if (post.status == SaveStatus.FAILED || post.status == SaveStatus.PARTIAL) {
                    TextButton(onClick = { onRetry(post.id) }) { Text(stringResource(R.string.action_retry)) }
                }
            }
            HorizontalDivider()
        }
    }
}
