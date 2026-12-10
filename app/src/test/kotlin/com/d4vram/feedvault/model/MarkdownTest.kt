package com.d4vram.feedvault.model

import com.d4vram.feedvault.model.Markdown.Block
import com.d4vram.feedvault.model.Markdown.Span
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {
    @Test fun `blocks`() = assertEquals(
        listOf(
            Block.Heading(2, "Título"),
            Block.Paragraph("Línea uno\nlínea dos"),
            Block.Bullet("uno"), Block.Bullet("dos"), Block.Bullet("viejo"),
            Block.Numbered(1, "primero"),
            Block.Quote("cita\nsigue"),
            Block.Code("val x = 1\n\nval y = 2"),
        ),
        Markdown.blocks("## Título\n\nLínea uno\nlínea dos\n\n- uno\n* dos\n\n• viejo\n\n1. primero\n\n> cita\n> sigue\n\n```kotlin\nval x = 1\n\nval y = 2\n```"),
    )

    @Test fun `plain text without blocks is one paragraph per blank line`() =
        assertEquals(listOf(Block.Paragraph("Hola"), Block.Paragraph("#hashtag y más")), Markdown.blocks("Hola\n\n#hashtag y más"))

    @Test fun `inline spans`() {
        val r = Markdown.inline("""a **b** *c* _d_ ~~e~~ `f*g` [h](https://x.y) \*i""")
        assertEquals("a b c d e f*g h *i", r.text)
        assertEquals(
            listOf(Span.Bold(2..2), Span.Italic(4..4), Span.Italic(6..6), Span.Strike(8..8), Span.Code(10..12), Span.Link(14..14, "https://x.y")),
            r.spans,
        )
    }

    @Test fun `bold ending in italic`() {
        val r = Markdown.inline("Uno **dos *tres***")
        assertEquals("Uno dos tres", r.text)
        assertEquals(listOf(Span.Bold(4..11), Span.Italic(8..11)), r.spans)
    }

    @Test fun `lone asterisks and snake_case stay as they are`() {
        assertEquals("2 * 3 = 6 y mi_var_x", Markdown.inline("2 * 3 = 6 y mi_var_x").text)
        assertEquals(emptyList<Span>(), Markdown.inline("2 * 3 = 6 y mi_var_x").spans)
    }

    @Test fun `only http links become links`() = assertEquals(emptyList<Span>(), Markdown.inline("[x](javascript:alert(1))").spans)

    @Test fun `plain strips the markup`() =
        assertEquals("Título\n\nUno dos la guía\n\n• uno\n\ncita", Markdown.plain("# Título\n\nUno **dos** [la guía](https://x.y)\n\n- uno\n\n> cita"))
}
