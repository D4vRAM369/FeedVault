package com.d4vram.feedvault.ui.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

/** Texto con sus enlaces pulsables: se abren en el navegador (LinkAnnotation de Compose, sin dependencias). */
@Composable
fun LinkedText(text: String, style: TextStyle) {
    val color = MaterialTheme.colorScheme.primary
    val annotated = remember(text, color) {
        val styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
            append(text)
            for (range in linkRanges(text)) {
                val link = text.substring(range)
                addLink(LinkAnnotation.Url(if (link.startsWith("www.", ignoreCase = true)) "https://$link" else link, styles), range.first, range.last + 1)
            }
        }
    }
    Text(annotated, style = style)
}

/**
 * Dónde hay enlaces (http, https o www.). La puntuación final no es del enlace («…post).» ), salvo un paréntesis
 * que cierra otro abierto dentro del propio enlace (Wikipedia: `Kotlin_(lenguaje)`).
 */
internal fun linkRanges(text: String): List<IntRange> = LINK.findAll(text).map { match ->
    val start = match.range.first
    var end = match.range.last
    while (end > start) {
        val c = text[end]
        val unbalanced = c == ')' && text.substring(start, end + 1).let { it.count { ch -> ch == ')' } > it.count { ch -> ch == '(' } }
        if (c in TRAILING || unbalanced) end-- else break
    }
    start..end
}.toList()

private val LINK = Regex("""(?:https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)
private const val TRAILING = ".,;:!?'»”…"
