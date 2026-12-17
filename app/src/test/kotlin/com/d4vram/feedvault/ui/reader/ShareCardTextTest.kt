package com.d4vram.feedvault.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareCardTextTest {
    @Test fun short_text_is_kept_as_plain_text() =
        assertEquals("Hola mundo", cardText("Hola **mundo**", title = null))

    @Test fun long_text_is_cut_at_a_word_with_an_ellipsis() {
        val text = cardText("palabra ".repeat(60), title = null)
        assertTrue(text.length <= 281)
        assertTrue(text.endsWith("palabra…"))
    }

    @Test fun media_markers_are_dropped() =
        assertEquals("Antes\n\nDespués", cardText("Antes\n\n📷 1\n\nDespués", title = null))

    @Test fun without_text_the_title_is_used() =
        assertEquals("Un artículo", cardText(null, title = "Un artículo"))
}
