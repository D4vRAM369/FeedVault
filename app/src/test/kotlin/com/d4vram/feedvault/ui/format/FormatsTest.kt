package com.d4vram.feedvault.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {
    private val min = 60_000L
    private val day = 24 * 60 * min
    private val now = 1_800_000_000_000L

    @Test fun relative_units() {
        assertEquals(Ago(AgoUnit.NOW, 0), relativeAgo(now - 20_000, now))
        assertEquals(Ago(AgoUnit.MINUTES, 2), relativeAgo(now - 2 * min, now))
        assertEquals(Ago(AgoUnit.HOURS, 5), relativeAgo(now - 5 * 60 * min, now))
        assertEquals(Ago(AgoUnit.DAYS, 1), relativeAgo(now - day, now))
        assertEquals(Ago(AgoUnit.WEEKS, 2), relativeAgo(now - 14 * day, now))
        assertEquals(Ago(AgoUnit.MONTHS, 7), relativeAgo(now - 213 * day, now))
        assertEquals(Ago(AgoUnit.YEARS, 1), relativeAgo(now - 366 * day, now))
    }

    @Test fun future_dates_count_as_now() = assertEquals(AgoUnit.NOW, relativeAgo(now + day, now).unit)

    @Test fun initials_from_names_and_handles() {
        assertEquals("MO", initials("Marisol Ortega"))
        assertEquals("P", initials("u/pepe"))
        assertEquals("AR", initials("@ana_ruiz"))
        assertEquals("?", initials(null))
    }
}
