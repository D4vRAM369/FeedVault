package com.d4vram.feedvault.model

/**
 * El subconjunto de Markdown que guardan los extractores (D-041): títulos `#`, párrafos, listas (`-`, `*`, `•` y `1.`),
 * citas `>`, bloques de código con ```, y en línea **negrita**, *cursiva*, ~~tachado~~, `código` y [enlaces](https://…).
 * Kotlin puro, sin Compose, para poder probarlo; el lector lo convierte en AnnotatedString.
 * El texto plano de siempre (posts viejos) sale como párrafos: se ve igual que antes.
 * ponytail: sin tablas, imágenes, HTML incrustado ni listas anidadas; añadir si un post real las trae.
 */
object Markdown {
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class Bullet(val text: String) : Block
        data class Numbered(val number: Int, val text: String) : Block
        data class Quote(val text: String) : Block
        data class Code(val text: String) : Block
    }

    sealed interface Span {
        val range: IntRange
        data class Bold(override val range: IntRange) : Span
        data class Italic(override val range: IntRange) : Span
        data class Strike(override val range: IntRange) : Span
        data class Code(override val range: IntRange) : Span
        data class Link(override val range: IntRange, val url: String) : Span
    }

    /** Texto ya sin marcas y dónde va cada estilo (rangos sobre ese texto). */
    data class Inline(val text: String, val spans: List<Span>)

    private val HEADING = Regex("""^(#{1,6})\s+(.+)$""")
    private val BULLET = Regex("""^\s*[-*•]\s+(.*)$""")
    private val NUMBERED = Regex("""^\s*(\d{1,9})[.)]\s+(.*)$""")
    private val QUOTE = Regex("""^\s*>\s?(.*)$""")
    private val FENCE = Regex("""^\s*```""")

    fun blocks(text: String): List<Block> {
        val lines = text.replace("\r\n", "\n").lines()
        val out = mutableListOf<Block>()
        var i = 0
        fun starts(line: String) = HEADING.matches(line) || BULLET.matches(line) || NUMBERED.matches(line) || QUOTE.matches(line) || FENCE.containsMatchIn(line)
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.isBlank() -> i++
                FENCE.containsMatchIn(line) -> {
                    val end = (i + 1 until lines.size).firstOrNull { FENCE.containsMatchIn(lines[it]) } ?: lines.size
                    out += Block.Code(lines.subList(i + 1, end).joinToString("\n"))
                    i = end + 1
                }
                HEADING.matches(line) -> { val m = HEADING.find(line)!!; out += Block.Heading(m.groupValues[1].length, m.groupValues[2].trim()); i++ }
                BULLET.matches(line) -> { out += Block.Bullet(BULLET.find(line)!!.groupValues[1].trim()); i++ }
                NUMBERED.matches(line) -> { val m = NUMBERED.find(line)!!; out += Block.Numbered(m.groupValues[1].toInt(), m.groupValues[2].trim()); i++ }
                QUOTE.matches(line) -> {
                    val quoted = mutableListOf<String>()
                    while (i < lines.size && QUOTE.matches(lines[i])) quoted += QUOTE.find(lines[i++])!!.groupValues[1]
                    out += Block.Quote(quoted.joinToString("\n").trim())
                }
                else -> {
                    val para = mutableListOf<String>()
                    while (i < lines.size && lines[i].isNotBlank() && (para.isEmpty() || !starts(lines[i]))) para += lines[i++]
                    out += Block.Paragraph(para.joinToString("\n").trim())
                }
            }
        }
        return out
    }

    fun inline(source: String): Inline {
        val sb = StringBuilder()
        val spans = mutableListOf<Span>()
        var i = 0
        // Busca el cierre `close` en source desde `from`; el contenido no puede empezar ni acabar en espacio.
        fun closing(close: String, from: Int): Int {
            var end = source.indexOf(close, from)
            // `**dos *tres***`: el cierre es el último `**` de la racha de asteriscos, no el primero.
            while (end >= 0 && close.length == 2 && end + 2 < source.length && source[end + 2] == close[0]) end++
            return if (end > from && !source[from].isWhitespace() && !source[end - 1].isWhitespace()) end else -1
        }
        fun wordChar(at: Int) = at in source.indices && source[at].isLetterOrDigit()
        // Estilo anidado: el contenido se procesa también (negrita con enlace dentro, etc.).
        fun nested(content: String, make: (IntRange) -> Span?) {
            val start = sb.length
            val inner = inline(content)
            sb.append(inner.text)
            inner.spans.forEach { s ->
                val shifted = (s.range.first + start)..(s.range.last + start)
                spans += when (s) {
                    is Span.Bold -> s.copy(range = shifted); is Span.Italic -> s.copy(range = shifted); is Span.Strike -> s.copy(range = shifted)
                    is Span.Code -> s.copy(range = shifted); is Span.Link -> s.copy(range = shifted)
                }
            }
            if (sb.length > start) make(start until sb.length)?.let { spans.add(spans.size - inner.spans.size, it) }
        }
        while (i < source.length) {
            val c = source[i]
            when {
                c == '\\' && i + 1 < source.length && source[i + 1] in ESCAPABLE -> { sb.append(source[i + 1]); i += 2 }
                c == '`' -> {
                    val end = source.indexOf('`', i + 1)
                    if (end > i + 1) { val start = sb.length; sb.append(source, i + 1, end); spans += Span.Code(start until sb.length); i = end + 1 }
                    else { sb.append(c); i++ }
                }
                source.startsWith("**", i) || source.startsWith("~~", i) -> {
                    val mark = source.substring(i, i + 2)
                    val end = closing(mark, i + 2)
                    if (end > 0) { nested(source.substring(i + 2, end)) { r -> if (mark == "**") Span.Bold(r) else Span.Strike(r) }; i = end + 2 }
                    else { sb.append(mark); i += 2 }
                }
                (c == '*' || c == '_') && !(c == '_' && wordChar(i - 1)) -> {
                    val end = closing(c.toString(), i + 1)
                    if (end > 0 && !(c == '_' && wordChar(end + 1))) { nested(source.substring(i + 1, end)) { Span.Italic(it) }; i = end + 1 }
                    else { sb.append(c); i++ }
                }
                c == '[' -> {
                    val close = source.indexOf("](", i + 1)
                    val end = if (close > i) source.indexOf(')', close + 2) else -1
                    val url = if (end > 0) source.substring(close + 2, end).trim() else ""
                    if (end > 0 && (url.startsWith("https://") || url.startsWith("http://"))) {
                        nested(source.substring(i + 1, close)) { Span.Link(it, url) }; i = end + 1
                    } else { sb.append(c); i++ }
                }
                else -> { sb.append(c); i++ }
            }
        }
        return Inline(sb.toString(), spans)
    }

    /** Para tarjetas, notificaciones y búsqueda: el texto sin marcas, con las listas como «• ». */
    fun plain(text: String): String = blocks(text).joinToString("\n\n") { b ->
        when (b) {
            is Block.Heading -> inline(b.text).text
            is Block.Paragraph -> inline(b.text).text
            is Block.Bullet -> "• " + inline(b.text).text
            is Block.Numbered -> "${b.number}. " + inline(b.text).text
            is Block.Quote -> inline(b.text).text
            is Block.Code -> b.text
        }
    }

    private const val ESCAPABLE = """\`*_[]()#>~-.!"""
}
