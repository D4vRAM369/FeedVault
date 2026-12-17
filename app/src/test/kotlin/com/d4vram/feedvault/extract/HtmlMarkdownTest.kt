package com.d4vram.feedvault.extract

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlMarkdownTest {
    private fun md(html: String, base: String = "https://www.reddit.com/") = HtmlMarkdown.convert(Jsoup.parse(html, base).body())

    @Test fun `inline formatting`() =
        assertEquals("Uno **dos** *tres* ~~cuatro~~ `cinco`", md("<p>Uno <strong>dos</strong> <em>tres</em> <del>cuatro</del> <code>cinco</code></p>"))

    @Test fun `b and i count as bold and italic`() = assertEquals("**a** *b*", md("<p><b>a</b> <i>b</i></p>"))

    @Test fun `nested bold is marked once, italic of bold stays`() =
        assertEquals("**doble** ***ambas***", md("<p><b><strong>doble</strong></b> <i><b>ambas</b></i></p>"))

    @Test fun `spaces stay outside the markers`() = assertEquals("muy **importante** ya", md("<p>muy<strong> importante </strong>ya</p>"))

    @Test fun `empty emphasis disappears`() = assertEquals("hola", md("<p>hola<strong> </strong></p>"))

    @Test fun `links keep their text and absolute url`() =
        assertEquals("Mira [la guía](https://www.reddit.com/r/test/wiki) y https://example.com",
            md("""<p>Mira <a href="/r/test/wiki">la guía</a> y <a href="https://example.com">https://example.com</a></p>"""))

    @Test fun `literal markdown characters are escaped`() = assertEquals("""2 \* 3 \[nota\] mi\_var""", md("<p>2 * 3 [nota] mi_var</p>"))

    @Test fun `paragraphs, lists, quotes, headings and code`() = assertEquals(
        """
        ## Título

        Párrafo con
        salto.

        - uno
        - **dos**

        1. primero
        2. segundo

        > cita

        ```
        val x = 1 * 2
        ```
        """.trimIndent(),
        md("<h2>Título</h2><p>Párrafo con<br>salto.</p><ul><li><p>uno</p></li><li><strong>dos</strong></li></ul>" +
            "<ol><li>primero</li><li>segundo</li></ol><blockquote><p>cita</p></blockquote><pre><code>val x = 1 * 2\n</code></pre>"),
    )

    @Test fun `bare text without blocks`() = assertEquals("solo **texto**", md("solo <b>texto</b>"))

    @Test fun text_with_breaks_keeps_br_and_collapses_html_spaces() {
        val p = org.jsoup.Jsoup.parse("<p>Uno\n   dos<br>tres <br/> cuatro</p>").selectFirst("p")!!
        org.junit.Assert.assertEquals("Uno dos\ntres\ncuatro", p.textWithBreaks())
    }

    // developer.android.com: cada <pre> va dentro de <devsite-code>, un elemento personalizado (error #110).
    @Test fun `code inside a custom element keeps its line breaks`() = assertEquals(
        "Antes:\n\n```\ndependencies {\n    def v = \"2\"\n}\n```",
        md("<p>Antes:</p><div><devsite-code><pre><span>dependencies</span> {\n<span>    def</span> v = \"2\"\n}</pre></devsite-code></div>"))
}
