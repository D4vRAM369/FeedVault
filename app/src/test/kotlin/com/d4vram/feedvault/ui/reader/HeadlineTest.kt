package com.d4vram.feedvault.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeadlineTest {
    @Test fun link_at_start_with_summary() =
        assertEquals(Headline("Titular", "https://a.com/n/1", "Resumen corto"), headline("[Titular](https://a.com/n/1) — Resumen corto"))

    @Test fun link_alone_has_no_summary() =
        assertEquals(Headline("Titular", "https://a.com/n/1", null), headline("[Titular](https://a.com/n/1)"))

    @Test fun text_before_the_link_is_not_a_headline() = assertNull(headline("11/26 [Titular](https://a.com/n/1)"))

    @Test fun plain_text_is_not_a_headline() = assertNull(headline("Un punto normal de una lista"))
}
