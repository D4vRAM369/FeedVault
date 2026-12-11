package com.d4vram.feedvault.extract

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
}
