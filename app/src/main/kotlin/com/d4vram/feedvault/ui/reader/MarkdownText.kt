package com.d4vram.feedvault.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.d4vram.feedvault.R
import com.d4vram.feedvault.share.ShareActivity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.model.Markdown.Block
import com.d4vram.feedvault.model.Markdown.Span

/**
 * El texto del post con su formato (D-041): títulos, listas, citas, código, negrita, cursiva, tachado y enlaces.
 * Los posts antiguos son texto plano y salen como antes (párrafos con sus enlaces pulsables).
 */
@Composable
fun MarkdownText(
    text: String,
    style: TextStyle,
    highlights: List<com.d4vram.feedvault.data.Highlight> = emptyList(),
    onHighlight: (com.d4vram.feedvault.data.Highlight) -> Unit = {},
    positions: HighlightPositions? = null,
) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val blocks = remember(text) { Markdown.blocks(text) }
    val links = TextLinkStyles(SpanStyle(color = cs.primary, textDecoration = TextDecoration.Underline))
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = cs.surfaceVariant)
    fun rich(source: String) = annotated(Markdown.inline(source), links, code)
    // Entre párrafos, una línea en blanco de verdad, como en el post original. Con 16 dp y la letra grande del lector
    // el hueco era menor que una línea y los párrafos parecían simples saltos de línea.
    val density = LocalDensity.current
    val blankLine = with(density) { (if (style.lineHeight.isSp) style.lineHeight else style.fontSize * 1.5f).toDp() }
    // Portada guardada (R1, paso 103): casi todo son puntos «[Titular](url) — resumen». Se pintan como filas que se tocan,
    // con un aviso arriba, en vez de una pared de enlaces subrayados.
    val headlines = remember(blocks) { blocks.associateWith { (it as? Block.Bullet)?.let { b -> headline(b.text) } } }
    val headlineCount = headlines.values.count { it != null }
    val frontPage = headlineCount >= 3 && headlineCount * 2 >= blocks.size
    val marks = remember(blocks, highlights, frontPage) { highlightMarks(blocks, highlights) { frontPage && headlines[it] != null } }
    fun marksOf(i: Int) = marks[i].orEmpty()
    Column {
        if (frontPage) {
            FrontPageNotice(headlineCount)
            Spacer(Modifier.height(12.dp))
        }
        blocks.forEachIndexed { i, block ->
            val row = headlines[block]?.takeIf { frontPage }
            if (row != null) {
                if (blocks.getOrNull(i - 1)?.let { headlines[it] } != null) HorizontalDivider(color = cs.outlineVariant)
                else if (i > 0) Spacer(Modifier.height(blankLine))
                HeadlineRow(row, style)
                return@forEachIndexed
            }
            // Puntos de una misma lista, juntos; el resto de bloques, separados como párrafos.
            val list = block is Block.Bullet || block is Block.Numbered
            val prevList = blocks.getOrNull(i - 1).let { it is Block.Bullet || it is Block.Numbered }
            if (i > 0) Spacer(Modifier.height(if (list && prevList) 6.dp else blankLine))
            when (block) {
                is Block.Heading -> MarkedText(
                    rich(block.text),
                    style = when (block.level) { 1 -> type.titleLarge; 2 -> type.titleMedium; else -> type.titleSmall },
                    marks = marksOf(i), onTap = onHighlight, positions = positions,
                    modifier = Modifier.semantics { heading() },
                )
                is Block.Paragraph -> MarkedText(rich(block.text), style, marksOf(i), onHighlight, positions)
                is Block.Bullet -> ListItem("•", rich(block.text), style, marksOf(i), onHighlight, positions)
                is Block.Numbered -> ListItem("${block.number}.", rich(block.text), style, marksOf(i), onHighlight, positions)
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(cs.primary))
                    Spacer(Modifier.width(12.dp))
                    MarkedText(rich(block.text), style, marksOf(i), onHighlight, positions, color = cs.onSurfaceVariant)
                }
                is Block.Code -> MarkedText(
                    AnnotatedString(block.text),
                    style = style.copy(fontFamily = FontFamily.Monospace, fontSize = type.bodyMedium.fontSize),
                    marks = marksOf(i), onTap = onHighlight, positions = positions,
                    softWrap = false,
                    modifier = Modifier.fillMaxWidth().background(cs.surfaceVariant, MaterialTheme.shapes.small)
                        .horizontalScroll(rememberScrollState()).padding(12.dp),
                )
            }
        }
    }
}

/** Un titular de portada: el enlace al principio del punto y, detrás, el resumen («[Titular](url) — resumen»). */
internal data class Headline(val title: String, val url: String, val summary: String?)

internal fun headline(source: String): Headline? {
    val inline = Markdown.inline(source)
    val link = inline.spans.filterIsInstance<Span.Link>().firstOrNull { it.range.first == 0 } ?: return null
    val summary = inline.text.substring(link.range.last + 1).trim().removePrefix("—").trim()
    return Headline(inline.text.substring(link.range).trim(), link.url, summary.ifEmpty { null })
}

@Composable
private fun FrontPageNotice(count: Int) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(cs.secondaryContainer, MaterialTheme.shapes.medium).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_news), contentDescription = null, tint = cs.onSecondaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(
            pluralStringResource(R.plurals.reader_front_page_notice, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSecondaryContainer,
        )
    }
}

/**
 * Fila que se toca entera: titular en el color de los enlaces, sin subrayado, resumen debajo y ↗ al final. Tocar abre la
 * noticia en el navegador; mantener pulsado ofrece guardarla en FeedVault (la misma hoja que «Compartir → FeedVault»).
 */
@Composable
private fun HeadlineRow(headline: Headline, style: TextStyle) {
    val cs = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    // Fuera de la selección de texto: si no, mantener pulsado seleccionaría el titular en vez de abrir el menú.
    DisableSelection {
        Box {
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(
                        onClickLabel = stringResource(R.string.reader_front_page_open),
                        onLongClickLabel = stringResource(R.string.reader_front_page_save),
                        onLongClick = { menu = true },
                    ) { runCatching { uriHandler.openUri(headline.url) } }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(headline.title, style = style.copy(fontWeight = FontWeight.Medium), color = cs.primary)
                    headline.summary?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reader_front_page_save)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
                    onClick = { menu = false; context.startActivity(ShareActivity.saveLink(context, headline.url)) },
                )
            }
        }
    }
}

@Composable
private fun ListItem(
    marker: String,
    text: AnnotatedString,
    style: TextStyle,
    marks: List<Pair<IntRange, com.d4vram.feedvault.data.Highlight>>,
    onHighlight: (com.d4vram.feedvault.data.Highlight) -> Unit,
    positions: HighlightPositions?,
) = Row {
    Text(marker, style = style, modifier = Modifier.width(24.dp))
    MarkedText(text, style, marks, onHighlight, positions, modifier = Modifier.weight(1f))
}

/**
 * Subrayados de cada bloque. Los trozos van en el orden en que la selección los junta: una viñeta es su «•» (o «3.»)
 * y luego su texto, porque el marcador también es texto seleccionable. Los titulares de portada no se seleccionan.
 */
private fun highlightMarks(
    blocks: List<Block>,
    highlights: List<com.d4vram.feedvault.data.Highlight>,
    skip: (Block) -> Boolean,
): Map<Int, List<Pair<IntRange, com.d4vram.feedvault.data.Highlight>>> {
    if (highlights.isEmpty()) return emptyMap()
    val owner = ArrayList<Int>() // bloque de cada trozo; -1 = marcador de viñeta (no se pinta)
    val segments = ArrayList<String>()
    blocks.forEachIndexed { i, b ->
        if (skip(b)) return@forEachIndexed
        when (b) {
            is Block.Bullet -> { owner += -1; segments += "•" }
            is Block.Numbered -> { owner += -1; segments += "${b.number}." }
            else -> Unit
        }
        owner += i
        segments += when (b) {
            is Block.Code -> b.text
            is Block.Heading -> Markdown.inline(b.text).text
            is Block.Paragraph -> Markdown.inline(b.text).text
            is Block.Bullet -> Markdown.inline(b.text).text
            is Block.Numbered -> Markdown.inline(b.text).text
            is Block.Quote -> Markdown.inline(b.text).text
        }
    }
    val byId = highlights.associateBy { it.id }
    return com.d4vram.feedvault.model.HighlightMatch.locate(segments, highlights.map { it.id to it.quote })
        .withIndex()
        .filter { owner[it.index] >= 0 && it.value.isNotEmpty() }
        .associate { (s, ranges) -> owner[s] to ranges.map { (range, id) -> range to byId.getValue(id) } }
}

/** Spans del modelo → AnnotatedString; además, las URL sueltas del texto también son enlaces (linkRanges). */
private fun annotated(inline: Markdown.Inline, links: TextLinkStyles, code: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(inline.text)
    for (span in inline.spans) {
        val start = span.range.first
        val end = span.range.last + 1
        when (span) {
            is Span.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
            is Span.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
            is Span.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, end)
            is Span.Code -> addStyle(code, start, end)
            is Span.Link -> addLink(LinkAnnotation.Url(span.url, links), start, end)
        }
    }
    val taken = inline.spans.filterIsInstance<Span.Link>().map { it.range }
    for (range in linkRanges(inline.text)) {
        if (taken.any { it.first <= range.last && range.first <= it.last }) continue
        val link = inline.text.substring(range)
        addLink(LinkAnnotation.Url(if (link.startsWith("www.", ignoreCase = true)) "https://$link" else link, links), range.first, range.last + 1)
    }
}
