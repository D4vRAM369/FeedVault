package com.d4vram.feedvault.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.save.FailureKind
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.ui.format.agoText
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.theme.FeedVaultText

/** Acciones que una tarjeta puede lanzar. */
class PostActions(
    val open: (Long) -> Unit,
    val retry: (Long) -> Unit,
    val pause: (Long) -> Unit,
    val openOriginal: (String) -> Unit,
    val toggleFavorite: (Long, Boolean) -> Unit,
    /** «Faltan medios ⟳»: igual que «Regenerar medios» del lector (en Reddit, Threads y Quora abre la captura). */
    val regenerate: (com.d4vram.feedvault.data.Post) -> Unit = { retry(it.id) },
)

/** Fondo de la tarjeta: superficie baja; si falló, con un poco del contenedor de error. */
@Composable
private fun cardColor(failed: Boolean): Color {
    val cs = MaterialTheme.colorScheme
    return if (failed) cs.errorContainer.copy(alpha = 0.28f).compositeOver(cs.surfaceContainerLow) else cs.surfaceContainerLow
}

/** Texto para TalkBack: categoría, autor, red, estado y el principio del texto. */
@Composable
private fun cardDescription(item: PostUi): String {
    val state = when (item.post.status) {
        SaveStatus.PENDING -> stringResource(R.string.card_saving) + ". "
        SaveStatus.PARTIAL -> stringResource(R.string.card_partial_short) + ". "
        SaveStatus.FAILED -> stringResource(R.string.card_failed_title) + ". "
        SaveStatus.OK -> ""
    }
    val category = item.category?.name ?: stringResource(R.string.category_unsorted)
    return stringResource(R.string.card_a11y, category, item.author, item.post.network.displayName()) + ". " + state + item.excerpt.take(80)
}

/** Tarjeta de la rejilla con sus cuatro estados: guardando, guardado, parcial y fallido. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun PostCard(
    item: PostUi,
    actions: PostActions,
    selected: Boolean = false,
    onSelect: () -> Unit = {},
    onLongPress: () -> Unit = {},
    selectionMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val post = item.post
    val status = post.status
    val failed = status == SaveStatus.FAILED
    val saving = status == SaveStatus.PENDING
    val description = cardDescription(item)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cardColor(failed),
        border = if (failed) BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)) else null,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .then(
                Modifier.combinedClickable(
                    onClick = {
                        when {
                            selectionMode -> onSelect()
                            failed -> Unit
                            else -> actions.open(post.id)
                        }
                    },
                    onLongClick = onLongPress,
                )
            )
            .semantics { contentDescription = description },
    ) {
        Column {
            val cover = item.cover
            if (cover != null && !saving && !failed) {
                MediaCover(cover, item.hue) {
                    if (cover.type == MediaType.VIDEO) {
                        cover.durationMs?.let { MediaPill(formatDuration(it), Alignment.BottomEnd) }
                    }
                    if (item.media.size > 1) MediaPill("1/${item.media.size}", Alignment.TopEnd)
                }
            }
            if (saving) SavingBlock()
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryLabel(item.hue, item.category?.name, Modifier.weight(1f))
                    if (post.favorite) {
                        FvIcon(R.drawable.ic_favorite_fill, stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.tertiary, size = 18.dp)
                    }
                    if (post.archived) {
                        FvIcon(R.drawable.ic_archive, stringResource(R.string.filter_archived), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                if (failed) FailedHeader(post.failureReason, post.network)
                Text(
                    item.excerpt,
                    style = FeedVaultText.cardExcerpt,
                    color = if (failed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = when {
                        failed -> 2
                        cover != null -> 4
                        else -> 7
                    },
                    overflow = TextOverflow.Ellipsis,
                )
                AuthorLine(item)
                if (status == SaveStatus.PARTIAL) {
                    PartialRetry(item) { actions.regenerate(post) }
                    FailureHint(post.failureReason, post.network, withReason = true)
                }
                if (saving) {
                    // Un guardado puede quedarse colgado (red, una librería que falla): siempre se puede parar o relanzar.
                    // FlowRow: en la rejilla la tarjeta es estrecha y una Row cortaba «Reintentar» y escondía el segundo botón.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { actions.retry(post.id) }, modifier = Modifier.heightIn(min = 36.dp), contentPadding = RetryPadding) {
                            FvIcon(R.drawable.ic_refresh, null, size = 18.dp)
                            Text(stringResource(R.string.action_retry), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(onClick = { actions.pause(post.id) }, modifier = Modifier.heightIn(min = 36.dp)) {
                            Text(stringResource(R.string.action_pause), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                if (failed) {
                    // FlowRow: en la rejilla la tarjeta es estrecha y una Row cortaba «Reintentar» y escondía el segundo botón.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { actions.retry(post.id) }, modifier = Modifier.heightIn(min = 36.dp), contentPadding = RetryPadding) {
                            FvIcon(R.drawable.ic_refresh, null, size = 18.dp)
                            Text(stringResource(R.string.action_retry), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(onClick = { actions.openOriginal(post.originalUrl) }, modifier = Modifier.heightIn(min = 36.dp)) {
                            Text(stringResource(R.string.action_original), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        // Último hijo del Box del Surface: se dibuja encima de la Column (si va antes, la Column lo tapa).
        if (selectionMode) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                androidx.compose.material3.Checkbox(
                    checked = selected,
                    onCheckedChange = { onSelect() },
                    colors = androidx.compose.material3.CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
    }
}

@Composable
private fun SavingBlock() {
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(88.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) { FvIcon(R.drawable.ic_downloading, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        LinearProgressIndicator(
            Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Text(stringResource(R.string.card_saving), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FailedHeader(reason: String?, network: com.d4vram.feedvault.model.Network) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FvIcon(R.drawable.ic_error, null, tint = MaterialTheme.colorScheme.error, size = 20.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.card_failed_title), style = MaterialTheme.typography.titleSmall)
            Text(
                // Sin límite de líneas: un post fallido no se abre en el lector, aquí es el único sitio donde se lee el motivo.
                failureText(reason),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FailureHint(reason, network)
        }
    }
}

@Composable
fun AuthorLine(item: PostUi) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(item.author, style = FeedVaultText.author, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.context.forEach { Text(it, style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NetworkBadge(item.post.network)
            if (item.post.goneAt != null) RescuedBadge()
            Text(agoText(item.post.savedAt), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Menos relleno que el de Material (24 dp por lado) para que «Reintentar» quepa en una tarjeta de la rejilla. */
private val RetryPadding = PaddingValues(start = 12.dp, end = 16.dp)

@Composable
private fun PartialRetry(item: PostUi, onRetry: () -> Unit) {
    Surface(
        onClick = onRetry,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FvIcon(R.drawable.ic_image_not_supported, null, size = 16.dp)
            Text(
                if (item.missingMedia > 0) {
                    pluralStringResource(R.plurals.card_partial_missing, item.media.size, item.missingMedia, item.media.size)
                } else {
                    stringResource(R.string.card_partial_short)
                },
                style = FeedVaultText.meta, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            // Icono y no texto: en la tarjeta de dos columnas «Reintentar» dejaba la etiqueta en una letra por línea.
            FvIcon(R.drawable.ic_refresh, stringResource(R.string.action_retry), size = 18.dp, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Fila de la vista de lista: miniatura de 72 dp, metadatos, extracto de dos líneas y favorito. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostRow(
    item: PostUi,
    actions: PostActions,
    selected: Boolean = false,
    onSelect: () -> Unit = {},
    onLongPress: () -> Unit = {},
    selectionMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val post = item.post
    val failed = post.status == SaveStatus.FAILED
    val colors = com.d4vram.feedvault.ui.theme.categoryColors(item.hue)
    val description = cardDescription(item)
    Row(
        modifier
            .fillMaxWidth()
            .then(
                Modifier.combinedClickable(
                    onClick = {
                        when {
                            selectionMode -> onSelect()
                            failed -> actions.retry(post.id)
                            else -> actions.open(post.id)
                        }
                    },
                    onLongClick = onLongPress,
                )
            )
            .semantics(mergeDescendants = false) { contentDescription = description }
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.align(Alignment.CenterVertically)) {
            if (selectionMode) {
                androidx.compose.material3.Checkbox(
                    checked = selected,
                    onCheckedChange = { onSelect() },
                    colors = androidx.compose.material3.CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
        Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.medium)) {
            val cover = item.cover
            if (cover != null && !failed) {
                MediaCover(cover, item.hue, ratio = 1f)
            } else {
                Box(Modifier.size(72.dp).background(colors.tint), contentAlignment = Alignment.Center) {
                    FvIcon(if (failed) R.drawable.ic_error else R.drawable.ic_notes, null, tint = colors.ink)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryTab(item.hue, width = 14.dp)
                Text(
                    item.category?.name ?: stringResource(R.string.category_unsorted),
                    style = FeedVaultText.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    color = colors.ink, maxLines = 1,
                )
                Text("·", style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(post.network.displayName().uppercase(), style = FeedVaultText.networkBadge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("·", style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(agoText(post.savedAt), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (post.archived) FvIcon(R.drawable.ic_archive, stringResource(R.string.filter_archived), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
            }
            Text(item.author, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.context.forEach { Text(it, style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(
                item.excerpt, style = FeedVaultText.cardExcerpt.copy(lineHeight = FeedVaultText.cardExcerpt.fontSize * 1.4f),
                color = if (failed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            StatusLine(item)
        }
        FvIconButton(
            icon = if (post.favorite) R.drawable.ic_favorite_fill else R.drawable.ic_favorite,
            contentDescription = stringResource(if (post.favorite) R.string.favorite_remove else R.string.favorite_add),
            onClick = { actions.toggleFavorite(post.id, !post.favorite) },
            tint = if (post.favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusLine(item: PostUi) {
    val (icon, text, color) = when (item.post.status) {
        SaveStatus.PENDING -> Triple(R.drawable.ic_downloading, stringResource(R.string.card_saving), MaterialTheme.colorScheme.primary)
        SaveStatus.PARTIAL -> Triple(
            R.drawable.ic_image_not_supported,
            stringResource(R.string.status_with_retry, stringResource(if (FailureKind.of(item.post.failureReason) == FailureKind.IMPORTED) R.string.card_imported_short else R.string.card_partial_short)),
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SaveStatus.FAILED -> Triple(
            R.drawable.ic_error,
            stringResource(R.string.status_with_retry, stringResource(R.string.card_failed_title)),
            MaterialTheme.colorScheme.error,
        )
        SaveStatus.OK -> return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FvIcon(icon, null, tint = color, size = 16.dp)
        Text(text, style = FeedVaultText.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = color)
    }
}

/** Motivo de fallo en palabras de persona, nunca el texto técnico del extractor (ese va en [FailureHint]). */
@Composable
fun failureText(reason: String?): String = when (FailureKind.of(reason)) {
    FailureKind.PAUSED -> stringResource(R.string.card_paused_reason)
    FailureKind.INTERRUPTED -> stringResource(R.string.card_interrupted_reason)
    FailureKind.IMPORTED -> stringResource(R.string.card_imported_reason)
    FailureKind.EMPTY_PAGE -> stringResource(R.string.card_empty_page_reason)
    FailureKind.ANTIBOT -> stringResource(R.string.failure_antibot)
    FailureKind.GONE -> stringResource(R.string.failure_gone)
    FailureKind.PRIVATE -> stringResource(R.string.failure_private)
    FailureKind.REJECTED -> stringResource(R.string.failure_rejected, FailureKind.httpCode(reason).orEmpty())
    FailureKind.TEMPORARY -> stringResource(R.string.failure_temporary)
    FailureKind.UNKNOWN -> stringResource(R.string.failure_unknown)
    null -> stringResource(R.string.card_failed_reason_default)
}

/**
 * Aviso pequeño bajo el motivo: si no se podrá guardar con esta versión, se dice; si FeedVault lo podría arreglar
 * ([FailureKind.fixable]), se sugiere un Issue con el motivo ya escrito. Nada en los temporales ni en los pausados.
 */
@Composable
fun FailureHint(reason: String?, network: com.d4vram.feedvault.model.Network, modifier: Modifier = Modifier, withReason: Boolean = false) {
    val kind = FailureKind.of(reason) ?: return
    if (!kind.dead && !kind.fixable) return
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (withReason) Text(failureText(reason), style = FeedVaultText.meta)
        val hint = when {
            kind == FailureKind.UNKNOWN -> stringResource(R.string.failure_hint_bug, reason.orEmpty().take(160))
            kind.fixable -> stringResource(R.string.failure_hint_report)
            else -> stringResource(R.string.failure_hint_cannot_save)
        }
        Text(hint, style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (kind.fixable) {
            // ponytail: solo red y motivo en el título, nunca la URL del post (puede ser de alguien); quien abre el Issue la añade si quiere.
            val title = "Can't save a ${network.name.lowercase()} post: ${reason.orEmpty().take(120)}"
            androidx.compose.material3.TextButton(
                onClick = { uri.openUri("$ISSUES_URL?title=${android.net.Uri.encode(title)}") },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 32.dp),
            ) { Text(stringResource(R.string.failure_report_issue), style = FeedVaultText.meta) }
        }
    }
}

private const val ISSUES_URL = "https://github.com/D4vRAM369/FeedVault/issues/new"
