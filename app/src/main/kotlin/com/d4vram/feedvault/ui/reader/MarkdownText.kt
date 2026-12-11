package com.d4vram.feedvault.ui.reader

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
fun MarkdownText(text: String, style: TextStyle) {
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
    Column {
        blocks.forEachIndexed { i, block ->
            // Puntos de una misma lista, juntos; el resto de bloques, separados como párrafos.
            val list = block is Block.Bullet || block is Block.Numbered
            val prevList = blocks.getOrNull(i - 1).let { it is Block.Bullet || it is Block.Numbered }
            if (i > 0) Spacer(Modifier.height(if (list && prevList) 6.dp else blankLine))
            when (block) {
                is Block.Heading -> Text(
                    rich(block.text),
                    style = when (block.level) { 1 -> type.titleLarge; 2 -> type.titleMedium; else -> type.titleSmall },
                    modifier = Modifier.semantics { heading() },
                )
                is Block.Paragraph -> Text(rich(block.text), style = style)
                is Block.Bullet -> ListItem("•", rich(block.text), style)
                is Block.Numbered -> ListItem("${block.number}.", rich(block.text), style)
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(cs.primary))
                    Spacer(Modifier.width(12.dp))
                    Text(rich(block.text), style = style, color = cs.onSurfaceVariant)
                }
                is Block.Code -> Text(
                    block.text,
                    style = style.copy(fontFamily = FontFamily.Monospace, fontSize = type.bodyMedium.fontSize),
                    softWrap = false,
                    modifier = Modifier.fillMaxWidth().background(cs.surfaceVariant, MaterialTheme.shapes.small)
                        .horizontalScroll(rememberScrollState()).padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun ListItem(marker: String, text: AnnotatedString, style: TextStyle) = Row {
    Text(marker, style = style, modifier = Modifier.width(24.dp))
    Text(text, style = style, modifier = Modifier.weight(1f))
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
