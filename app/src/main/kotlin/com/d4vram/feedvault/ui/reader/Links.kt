package com.d4vram.feedvault.ui.reader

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
