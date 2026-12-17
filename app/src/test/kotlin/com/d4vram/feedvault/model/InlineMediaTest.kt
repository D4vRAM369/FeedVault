package com.d4vram.feedvault.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineMediaTest {
    @Test fun splits_text_at_marker_lines_with_zero_based_indexes() {
        assertEquals(
            listOf(InlineMedia.Part.Text("Antes"), InlineMedia.Part.Media(1), InlineMedia.Part.Text("Entre"), InlineMedia.Part.Media(2), InlineMedia.Part.Text("Después")),
            InlineMedia.split("Antes\n\n📷 2\n\nEntre\n\n🎬 3\n\nDespués", mediaCount = 3),
        )
    }

    @Test fun marker_inside_a_sentence_or_out_of_range_stays_text() {
        // Solo cuenta una línea que es la marca entera, y que apunta a un medio que existe.
        assertEquals(listOf(InlineMedia.Part.Text("Mira 📷 2 aquí\n\n📷 9")), InlineMedia.split("Mira 📷 2 aquí\n\n📷 9", mediaCount = 3))
    }

    @Test fun text_without_markers_is_one_part() {
        assertEquals(listOf(InlineMedia.Part.Text("Solo texto")), InlineMedia.split("Solo texto", mediaCount = 2))
    }
}
