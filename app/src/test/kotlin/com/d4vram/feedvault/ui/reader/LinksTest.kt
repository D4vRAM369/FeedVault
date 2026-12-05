package com.d4vram.feedvault.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class LinksTest {
    private fun found(text: String) = linkRanges(text).map { text.substring(it) }

    @Test fun finds_http_and_https_links() =
        assertEquals(listOf("https://example.com/a?b=1", "http://x.org"), found("Mira https://example.com/a?b=1 y http://x.org hoy"))

    @Test fun trailing_punctuation_is_not_part_of_the_link() =
        assertEquals(listOf("https://example.com/post", "https://a.io"), found("(https://example.com/post). Y https://a.io!"))

    @Test fun parentheses_inside_the_link_are_kept() =
        assertEquals(listOf("https://en.wikipedia.org/wiki/Kotlin_(lenguaje)"), found("Ver https://en.wikipedia.org/wiki/Kotlin_(lenguaje)."))

    @Test fun www_without_scheme_is_a_link() = assertEquals(listOf("www.example.com"), found("en www.example.com."))

    @Test fun text_without_links_has_none() = assertEquals(emptyList<String>(), found("sin enlaces, ni siquiera a.b"))
}
