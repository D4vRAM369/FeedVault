package com.d4vram.feedvault.ui.search

import com.d4vram.feedvault.model.Markdown
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.components.CategoryTab
import com.d4vram.feedvault.ui.components.EmptyState
import com.d4vram.feedvault.ui.components.FvChip
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.components.PostUi
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors
import com.d4vram.feedvault.ui.theme.oklch

@Composable
fun SearchScreen(
    query: String,
    state: SearchState,
    recent: List<String>,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    onToggleFavorites: () -> Unit,
    onToggleMedia: () -> Unit,
    onClearRecent: () -> Unit,
    onOpen: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).fillMaxWidth().height(56.dp)
                    .background(cs.surfaceContainerHigh, RoundedCornerShape(28.dp)).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FvIcon(R.drawable.ic_search, null, tint = cs.onSurfaceVariant)
                val label = stringResource(R.string.search_label)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MaterialTheme.typography.bodyMedium.fontFamily, fontSize = MaterialTheme.typography.titleMedium.fontSize, lineHeight = MaterialTheme.typography.titleMedium.lineHeight * 24f / 22f, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit(); focusManager.clearFocus() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = label },
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text(
                                if (state.total > 0) pluralStringResource(R.plurals.search_placeholder, state.total, state.total) else label,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
                                color = cs.onSurfaceVariant,
                            )
                        }
                        inner()
                    },
                )
                if (query.isNotEmpty()) FvIconButton(R.drawable.ic_close, stringResource(R.string.search_clear), onClear)
            }
        }
        item {
            LazyRow(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                item { FvChip(stringResource(R.string.filter_favorites), state.filters.favoritesOnly, onToggleFavorites) }
                item { FvChip(stringResource(R.string.filter_has_media), state.filters.withMedia, onToggleMedia) }
            }
        }

        val results = state.results
        when {
            results == null -> {
                if (recent.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.search_recent).uppercase(), style = FeedVaultText.overline, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                            TextButton(onClick = onClearRecent) { Text(stringResource(R.string.search_clear_recent)) }
                        }
                    }
                    items(recent) { q ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onQuery(q) }.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            FvIcon(R.drawable.ic_history, null, tint = cs.onSurfaceVariant, size = 22.dp)
                            Text(q, style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), modifier = Modifier.weight(1f))
                            FvIcon(R.drawable.ic_north_west, null, tint = cs.onSurfaceVariant, size = 20.dp)
                        }
                    }
                } else {
                    item {
                        Text(
                            stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    }
                }
            }
            results.isEmpty() -> item {
                EmptyState(
                    title = stringResource(R.string.search_none_title, state.query),
                    body = stringResource(R.string.search_none_body),
                    modifier = Modifier.fillMaxWidth(),
                    discSize = 96.dp,
                    glyph = { FvIcon(R.drawable.ic_search_off, null, size = 44.dp) },
                    action = { FilledTonalButton(onClick = onClear) { Text(stringResource(R.string.search_clear)) } },
                )
            }
            else -> {
                item {
                    Text(
                        pluralStringResource(R.plurals.search_count, results.size, results.size),
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
                items(results, key = { it.id }) { item ->
                    HorizontalDivider(color = cs.outlineVariant)
                    ResultRow(item, state.query) { onSubmit(); onOpen(item.id) }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(item: PostUi, query: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val colors = categoryColors(item.hue)
    val dark = com.d4vram.feedvault.ui.theme.LocalDarkTheme.current
    // Resaltado en el tono «Tide» translúcido, como en el diseño.
    val highlight = if (dark) oklch(0.8f, 0.11f, 185f, alpha = 0.28f) else oklch(0.75f, 0.12f, 185f, alpha = 0.35f)
    // La nota está en el índice FTS: si la palabra solo aparece ahí, el fragmento sale de la nota y se dice.
    val body = listOfNotNull(item.post.title, item.post.text?.let(Markdown::plain)).joinToString(" ").ifBlank { item.excerpt }
    val bodySnippet = SearchQuery.snippet(body, query)
    val noteSnippet = item.post.note?.takeIf { it.isNotBlank() && bodySnippet.hit.isEmpty() }?.let { SearchQuery.snippet(it, query) }
    val fromNote = noteSnippet != null && noteSnippet.hit.isNotEmpty()
    val snippet = if (fromNote) noteSnippet!! else bodySnippet
    val noteLabel = stringResource(R.string.reader_your_note)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CategoryTab(item.hue, width = 14.dp)
            Text(item.category?.name ?: stringResource(R.string.category_unsorted), style = FeedVaultText.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = colors.ink)
            Text("·", style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            Text(item.post.network.displayName().uppercase(), style = FeedVaultText.networkBadge, color = cs.onSurfaceVariant)
            Text("·", style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            Text(item.author, style = FeedVaultText.meta, color = cs.onSurfaceVariant, maxLines = 1)
        }
        Text(
            buildAnnotatedString {
                if (fromNote) withStyle(SpanStyle(color = cs.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append("$noteLabel · ") }
                append(snippet.before)
                withStyle(SpanStyle(background = highlight, color = cs.onSurface)) { append(snippet.hit) }
                append(snippet.after)
            },
            style = FeedVaultText.searchSnippet,
        )
    }
}
