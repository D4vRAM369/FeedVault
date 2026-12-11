package com.d4vram.feedvault.extract

import org.junit.Assert.assertEquals
import org.junit.Test

class UiChromeTest {
    @Test fun drops_whole_lines_that_are_interface_buttons() {
        val text = "Repost si te identificas\n\nView all 62 comments\nAdd a comment...\n29,114 likes\nVer los 12 comentarios\nAñade un comentario…\nVer traducción"
        assertEquals("Repost si te identificas", UiChrome.strip(text))
    }

    @Test fun keeps_the_author_talking_about_comments() {
        val text = "¿Cuál eliges? ¡Te leo en comentarios!\n\nAdd a comment if you agree with me"
        assertEquals(text, UiChrome.strip(text))
    }
}
