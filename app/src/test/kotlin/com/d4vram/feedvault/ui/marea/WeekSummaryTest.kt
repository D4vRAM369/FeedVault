package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class WeekSummaryTest {
    private val zone = ZoneOffset.UTC
    // Semana del lunes 7 al domingo 13 de diciembre de 2026.
    private val end = LocalDate.of(2026, 12, 13)

    private fun at(date: LocalDate, hour: Int = 12) = LocalDateTime.of(date, java.time.LocalTime.of(hour, 0)).toInstant(zone).toEpochMilli()

    private fun post(id: Long, saved: LocalDate, network: Network = Network.X, seen: LocalDate? = null, gone: LocalDate? = null) = Post(
        id = id, canonicalUrl = "https://a.com/$id", originalUrl = "https://a.com/$id", network = network, title = null, text = null,
        authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
        savedAt = at(saved), status = SaveStatus.OK, failureReason = null, categoryId = null,
        lastSeenAt = seen?.let(::at), goneAt = gone?.let(::at),
    )

    @Test fun week_end_is_today_on_the_last_day_else_last_week() {
        assertEquals(end, WeekSummary.lastWeekEnd(end, DayOfWeek.MONDAY)) // domingo: la semana en curso
        assertEquals(end, WeekSummary.lastWeekEnd(LocalDate.of(2026, 12, 14), DayOfWeek.MONDAY)) // lunes: la que acaba de cerrar
        assertEquals(end, WeekSummary.lastWeekEnd(LocalDate.of(2026, 12, 19), DayOfWeek.MONDAY)) // sábado siguiente
        // Semana de domingo a sábado (inglés de EE. UU.): cierra el sábado.
        assertEquals(LocalDate.of(2026, 12, 12), WeekSummary.lastWeekEnd(end, DayOfWeek.SUNDAY))
    }

    @Test fun counts_only_inside_the_week() {
        val library = listOf(
            post(1, LocalDate.of(2026, 12, 7)), // lunes, primer día
            post(2, LocalDate.of(2026, 12, 13), Network.INSTAGRAM), // domingo, último día
            post(3, LocalDate.of(2026, 12, 9)),
            post(4, LocalDate.of(2026, 12, 6)), // domingo anterior: fuera
            post(5, LocalDate.of(2026, 12, 14)), // lunes siguiente: fuera
        )
        val s = WeekSummary.of(library, emptyList(), end, zone)
        assertEquals(LocalDate.of(2026, 12, 7), s.start)
        assertEquals(3, s.saved)
        assertEquals(listOf(Network.X to 2, Network.INSTAGRAM to 1), s.savedByNetwork)
    }

    @Test fun reopened_counts_old_posts_only() {
        val library = listOf(
            post(1, LocalDate.of(2026, 1, 1), seen = LocalDate.of(2026, 12, 8)), // antiguo, abierto en la semana
            post(2, LocalDate.of(2026, 12, 9), seen = LocalDate.of(2026, 12, 9)), // guardado y abierto en la semana: no es «volver»
            post(3, LocalDate.of(2026, 1, 1), seen = LocalDate.of(2026, 12, 1)), // abierto antes
        )
        assertEquals(1, WeekSummary.of(library, emptyList(), end, zone).reopened)
    }

    @Test fun highlights_rescued_and_year_ago() {
        val library = listOf(
            post(1, LocalDate.of(2025, 12, 10)), // misma semana del año pasado
            post(2, LocalDate.of(2025, 12, 20)), // otra semana
            post(3, LocalDate.of(2026, 3, 1), gone = LocalDate.of(2026, 12, 11)),
        )
        val s = WeekSummary.of(library, listOf(at(LocalDate.of(2026, 12, 8)), at(LocalDate.of(2026, 11, 30))), end, zone)
        assertEquals(1, s.highlights)
        assertEquals(listOf(3L), s.rescued.map { it.id })
        assertEquals(listOf(1L), s.yearAgo.map { it.id })
    }

    @Test fun empty_week_is_empty() {
        assertTrue(WeekSummary.of(listOf(post(1, LocalDate.of(2026, 5, 5))), emptyList(), end, zone).isEmpty)
    }
}
