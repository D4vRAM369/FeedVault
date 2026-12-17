package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XPageParserTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/x/$name")!!.readText()

    @Test fun long_post_keeps_every_paragraph_emoji_and_link_of_the_open_post() {
        val expected = "What is this?? 💀\n\nSomeone built a whole toolkit.\n\nIt lets you...\n~ Detect your hardware.\n~ Pick a model.\n" +
            "#AI by @XDevelopers https://t.co/AbCdEf123"
        assertEquals(expected, XPageParser.text(fixture("page_long.html")))
    }

    @Test fun mobile_web_reads_the_whole_post_from_the_screen_reader_heading() {
        assertEquals(
            "Primer párrafo con \"comillas\".\n\n~ Punto uno.\n~ Punto dos 🔥\n\nÚltimo párrafo.",
            XPageParser.text(fixture("page_mobile.html")),
        )
        assertEquals("Hello", XPageParser.fromHeading("Name on X: \"Hello\""))
    }

    @Test fun page_without_post_gives_null() {
        assertNull(XPageParser.text("<html><body><div>Log in to X</div></body></html>"))
    }

    @Test fun article_reads_title_markdown_and_media_in_order() {
        val post = XPageParser.article(fixture("page_article.html"))!!
        assertEquals("Mi artículo", post.title)
        assertEquals("Tuit\n\n## Mi artículo\n\n## Parte\n\nHola **fuerte**\n\n- uno\n- dos 🔥\n\n📷 2\n\n🎬 3", post.text)
        // Ni el avatar, ni el emoji, ni la miniatura del vídeo: solo portada, fotos y vídeos del artículo.
        assertEquals(
            listOf(
                MediaType.IMAGE to "https://pbs.twimg.com/media/COVER?format=jpg&name=orig",
                MediaType.IMAGE to "https://pbs.twimg.com/media/IMG1?format=jpg&name=orig",
                MediaType.VIDEO to "https://video.twimg.com/amplify_video/1/vid/avc1/1920x1080/a.mp4?tag=29",
            ),
            post.media.map { it.type to it.url },
        )
        assertEquals(1920 to 1080, post.media.last().let { it.width to it.height }) // de la URL del vídeo
    }

    @Test fun normal_tweet_page_is_not_an_article() {
        assertNull(XPageParser.article(fixture("page_mobile.html")))
    }

    @Test fun article_page_without_tweet_heading_uses_the_saved_tweet_text() {
        // En la página de un artículo el h1 es el título, no «Nombre en X: "tuit"»: el tuit sale del que ya guardó el CDN.
        val html = fixture("page_article.html").replace(Regex("<h1[^>]*>.*?</h1>"), "<h1>Mi artículo</h1>")
        assertEquals("Tuit del CDN\n\n## Mi artículo", XPageParser.article(html, tweetText = "Tuit del CDN")!!.text!!.substringBefore("\n\n## Parte"))
    }

    @Test fun article_with_empty_body_is_not_ready() {
        assertNull(XPageParser.article("<html><body><div data-article-part=\"title\">T</div><div data-article-part=\"body\"> </div></body></html>"))
    }
}
