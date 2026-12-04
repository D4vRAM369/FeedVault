package com.d4vram.feedvault.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryTest {
    @Test fun words_become_prefix_terms() = assertEquals("pan* con* tomate*", SearchQuery.toFts("Pan con tomate"))

    @Test fun quotes_and_operators_are_stripped() = assertEquals("near* and* x*", SearchQuery.toFts("\"NEAR\" AND -x"))

    @Test fun nothing_to_search_is_null() {
        assertNull(SearchQuery.toFts("  ¿¡ -- \"\" "))
        assertNull(SearchQuery.toFts(""))
    }

    @Test fun accented_words_are_kept() = assertEquals("canción*", SearchQuery.toFts("canción"))

    @Test fun fold_keeps_length_and_drops_accents() {
        val text = "Canción Ñandú"
        val folded = SearchQuery.fold(text)
        assertEquals(text.length, folded.length)
        assertEquals("cancion nandu", folded)
    }

    @Test fun snippet_highlights_ignoring_case_and_accents() {
        val s = SearchQuery.snippet("Una Canción preciosa", "cancion")
        assertEquals("Una ", s.before)
        assertEquals("Canción", s.hit)
        assertEquals(" preciosa", s.after)
    }

    @Test fun snippet_trims_long_text_with_ellipses() {
        val text = "a".repeat(100) + " target " + "b".repeat(200)
        val s = SearchQuery.snippet(text, "target", before = 10, after = 10)
        assertEquals("…" + "a".repeat(9) + " ", s.before)
        assertEquals("target", s.hit)
        assertEquals(" " + "b".repeat(9) + "…", s.after)
    }

    @Test fun snippet_without_match_shows_the_start() {
        val s = SearchQuery.snippet("hola mundo", "autor")
        assertEquals("hola mundo", s.before)
        assertEquals("", s.hit)
    }
}
