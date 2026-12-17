package com.d4vram.feedvault.ui.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.HighlightDao
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvChip
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.NetworkBadge
import com.d4vram.feedvault.ui.format.agoText
import com.d4vram.feedvault.ui.reader.Quote
import com.d4vram.feedvault.ui.theme.HighlightColors

/**
 * Pantalla «Subrayados» (mockup 2B): todos los de la biblioteca, el más reciente arriba. Filtro por color (los puntos,
 * sin nombre) y «Con nota». Tocar uno abre su post. Los de posts en la papelera no salen.
 */
@Composable
fun HighlightsScreen(dao: HighlightDao, open: (Long) -> Unit, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val flow = remember(dao) { dao.observeAll() }
    val all by flow.collectAsStateWithLifecycle(initialValue = null)
    var color by rememberSaveable { mutableStateOf<Int?>(null) }
    var withNote by rememberSaveable { mutableStateOf(false) }
    val shown = all.orEmpty().filter { (color == null || it.highlight.color == color) && (!withNote || it.highlight.note != null) }
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.highlights_title), style = MaterialTheme.typography.titleLarge)
        }
        val list = all ?: return@Column
        if (list.isEmpty()) {
            EmptyState(
                stringResource(R.string.highlights_empty_title), stringResource(R.string.highlights_empty_body),
                Modifier.align(Alignment.CenterHorizontally),
                glyph = { FvIcon(R.drawable.ic_ink_highlighter, null, size = 36.dp) },
            )
            return@Column
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FvChip(stringResource(R.string.highlights_all, list.size), selected = color == null && !withNote, onClick = { color = null; withNote = false }) }
            // Solo los colores que se usan: un filtro que no encuentra nada es ruido.
            items(list.map { it.highlight.color }.distinct().sorted()) { c ->
                val label = stringResource(R.string.highlights_filter_color, c + 1)
                FvChip(
                    "", selected = color == c, onClick = { color = if (color == c) null else c },
                    leading = { Box(Modifier.size(16.dp).background(HighlightColors.dot(c), CircleShape)) },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
            if (list.any { it.highlight.note != null }) item {
                FvChip(
                    stringResource(R.string.highlights_with_note), selected = withNote, onClick = { withNote = !withNote },
                    leading = { FvIcon(R.drawable.ic_edit_note, null, size = 18.dp) },
                )
            }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.highlight.id }) { row ->
                val post = row.post
                Column(
                    Modifier.fillMaxWidth().background(cs.surfaceContainerLowest, MaterialTheme.shapes.large)
                        .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.large)
                        .clickable { open(post.id) }.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NetworkBadge(post.network)
                        val source = listOfNotNull(post.authorName ?: post.authorHandle, agoText(row.highlight.createdAt)).joinToString(" · ")
                        Text(source, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    post.title?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Quote(row.highlight, MaterialTheme.typography.bodyLarge, maxLines = 8)
                }
            }
        }
    }
}
