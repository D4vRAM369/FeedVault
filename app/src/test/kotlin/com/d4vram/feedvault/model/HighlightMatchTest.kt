package com.d4vram.feedvault.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightMatchTest {
    @Test fun finds_a_phrase_inside_one_paragraph() {
        val r = HighlightMatch.locate(listOf("Leemos mucho y recordamos poco."), listOf(1L to "recordamos poco"))
        assertEquals(listOf(listOf(15..29 to 1L)), r)
    }

    @Test fun a_selection_across_paragraphs_marks_both_whatever_joined_them() {
        val segments = listOf("Primer párrafo.", "Segundo párrafo.")
        for (joined in listOf("párrafo.\nSegundo", "párrafo.Segundo", "párrafo. Segundo")) {
            val r = HighlightMatch.locate(segments, listOf(7L to joined))
            assertEquals(listOf(7..14 to 7L), r[0])
            assertEquals(listOf(0..6 to 7L), r[1])
        }
    }

    @Test fun a_bullet_marker_in_the_selection_still_matches() {
        val r = HighlightMatch.locate(listOf("Antes de la lista", "•", "punto uno"), listOf(3L to "lista\n•punto"))
        assertEquals(listOf(12..16 to 3L), r[0])
        assertEquals(listOf(0..0 to 3L), r[1])
        assertEquals(listOf(0..4 to 3L), r[2])
    }

    @Test fun text_that_is_no_longer_there_is_skipped() {
        val r = HighlightMatch.locate(listOf("Texto regenerado"), listOf(1L to "frase vieja", 2L to "   "))
        assertEquals(listOf(emptyList<Pair<IntRange, Long>>()), r)
    }

    @Test fun order_follows_the_text_and_missing_go_last() {
        val text = "uno dos tres"
        assertEquals(listOf("uno", "tres", "nada"), listOf("nada", "tres", "uno").sortedBy { HighlightMatch.order(text, it) })
    }
}
