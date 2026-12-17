package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MareaPickerTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 4)
    private val day = 24L * 60 * 60 * 1000
    private val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun post(id: Long, daysAgo: Long, archived: Boolean = false, openCount: Int = 0, seenDaysAgo: Long? = null) = Post(
        id = id, canonicalUrl = "https://a.com/$id", originalUrl = "https://a.com/$id", network = Network.WEB, title = null, text = null,
        authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
        savedAt = startOfToday - daysAgo * day + 1000, status = SaveStatus.OK, failureReason = null, categoryId = null,
        archived = archived, openCount = openCount, lastSeenAt = seenDaysAgo?.let { startOfToday - it * day },
    )

    @Test fun excludes_archived_and_saved_today() {
        val picked = MareaPicker.pick(listOf(post(1, 0), post(2, 3, archived = true), post(3, 3)), today, zone)
        assertEquals(listOf(3L), picked)
    }

    @Test fun anniversaries_come_first() {
        val anniversary = post(9, 365) // 4 dic 2025
        val picked = MareaPicker.pick((1L..20).map { post(it, 400 + it) } + anniversary, today, zone)
        assertEquals(9L, picked.first())
        assertTrue(MareaPicker.isAnniversary(anniversary.savedAt, today, zone))
        assertEquals(1, MareaPicker.yearsAgo(anniversary.savedAt, today, zone))
    }

    @Test fun same_day_same_selection_and_capped() {
        val posts = (1L..30).map { post(it, it) }
        val a = MareaPicker.pick(posts, today, zone)
        assertEquals(a, MareaPicker.pick(posts.shuffled(), today, zone))
        assertEquals(MareaPicker.DAILY, a.size)
        assertEquals(a.size, a.toSet().size)
    }

    @Test fun never_reopened_and_long_untouched_weigh_more() {
        val now = startOfToday
        assertTrue(MareaPicker.weight(post(1, 100), now) > MareaPicker.weight(post(2, 10), now))
        assertTrue(MareaPicker.weight(post(1, 100), now) > MareaPicker.weight(post(1, 100, openCount = 1, seenDaysAgo = 100), now))
        assertTrue(MareaPicker.weight(post(1, 100, openCount = 1, seenDaysAgo = 90), now) > MareaPicker.weight(post(1, 100, openCount = 1, seenDaysAgo = 2), now))
    }

    @Test fun weighting_favours_old_untouched_posts_over_many_days() {
        // Uno muy olvidado frente a muchos abiertos ayer: debe salir casi siempre.
        val posts = listOf(post(1, 300)) + (2L..40).map { post(it, 30, openCount = 3, seenDaysAgo = 1) }
        val hits = (0 until 100).count { 1L in MareaPicker.pick(posts, today.plusDays(it.toLong()), zone) }
        assertTrue("salió $hits/100", hits > 80)
        assertFalse(MareaPicker.isAnniversary(post(2, 30).savedAt, today, zone))
    }

    @Test fun snoozed_stays_out_until_its_day_then_comes_first() {
        val later = post(5, 50).copy(snoozedUntil = startOfToday + day) // vuelve mañana
        val due = post(6, 50).copy(snoozedUntil = startOfToday) // vuelve hoy
        val posts = (1L..30).map { post(it + 10, 400) } + later + due
        val picked = MareaPicker.pick(posts, today, zone)
        assertFalse(5L in picked)
        assertEquals(6L, picked.first())
        // Mañana tocan los dos (el 6 seguiría marcado si hoy no se llegó a ver): el que tocaba antes, primero.
        assertEquals(listOf(6L, 5L), MareaPicker.pick(posts, today.plusDays(1), zone).take(2))
    }

    @Test fun snooze_counts_whole_days() {
        assertEquals(startOfToday + MareaPicker.SNOOZE_DAYS * day, MareaPicker.snoozeUntil(today, zone))
        // Mantener pulsado «Más tarde»: cada opción vuelve al empezar ese día, no a esta hora.
        for (days in MareaPicker.SNOOZE_OPTIONS) {
            assertEquals(today.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli(), MareaPicker.snoozeUntil(today, zone, days))
        }
    }

    @Test fun size_picks_three_seven_or_twelve() {
        val posts = (1L..30).map { post(it, it) }
        for (n in MareaPicker.SIZES) assertEquals(n, MareaPicker.pick(posts, today, zone, MareaConfig(size = n)).size)
        // Más grande = la misma marea con más al final (cambiarla en Ajustes no baraja lo ya visto).
        assertEquals(MareaPicker.pick(posts, today, zone, MareaConfig(size = 3)), MareaPicker.pick(posts, today, zone, MareaConfig(size = 12)).take(3))
    }

    @Test fun more_never_repeats_and_continues_the_same_draw() {
        val posts = (1L..30).map { post(it, it) }
        val first = MareaPicker.pick(posts, today, zone, MareaConfig(size = 7))
        val more = MareaPicker.more(posts, first, today, zone, MareaConfig(size = 7))
        assertTrue(more.none { it in first })
        assertEquals(MareaPicker.pick(posts, today, zone, MareaConfig(size = 14)), first + more)
        assertEquals(emptyList<Long>(), MareaPicker.more(posts, posts.map { it.id }, today, zone, MareaConfig(size = 7)))
    }

    @Test fun summary_counts_later_and_let_go() {
        // 1 normal, 2 aplazado hasta mañana, 3 soltado (ya no está en la biblioteca), 4 aplazado que hoy ya toca.
        val library = listOf(post(1, 10), post(2, 10).copy(snoozedUntil = startOfToday + day), post(4, 10).copy(snoozedUntil = startOfToday))
            .associateBy { it.id }
        assertEquals(MareaSummary(total = 4, later = 1, letGo = 1), MareaSummary.of(listOf(1L, 2L, 3L, 4L), library, startOfToday))
    }

    @Test fun rest_days_keep_recent_saves_out() {
        val posts = listOf(post(1, 2), post(2, 6), post(3, 7), post(4, 40))
        assertEquals(setOf(1L, 2L, 3L, 4L), MareaPicker.pick(posts, today, zone, MareaConfig(restDays = 1)).toSet())
        // Reposo de una semana: lo guardado hace 6 días aún no vuelve; el de hace 7 sí.
        assertEquals(setOf(3L, 4L), MareaPicker.pick(posts, today, zone, MareaConfig(restDays = 7)).toSet())
        assertEquals(setOf(4L), MareaPicker.pick(posts, today, zone, MareaConfig(restDays = 30)).toSet())
    }

    @Test fun excluded_categories_never_come_back() {
        val posts = listOf(post(1, 10).copy(categoryId = 5), post(2, 10).copy(categoryId = 6), post(3, 10))
        assertEquals(setOf(2L, 3L), MareaPicker.pick(posts, today, zone, MareaConfig(excluded = setOf(5L))).toSet())
    }

    @Test fun mode_forgotten_and_favorites() {
        val posts = listOf(post(1, 10), post(2, 10, openCount = 2, seenDaysAgo = 5), post(3, 10).copy(favorite = true))
        assertEquals(setOf(1L, 3L), MareaPicker.pick(posts, today, zone, MareaConfig(mode = MareaMode.FORGOTTEN)).toSet())
        assertEquals(listOf(3L), MareaPicker.pick(posts, today, zone, MareaConfig(mode = MareaMode.FAVORITES)))
    }

    // Marea de subrayados (mockup 3A).
    private fun hl(id: Long, post: Post, daysAgo: Long, snoozedInDays: Long? = null) = com.d4vram.feedvault.data.HighlightWithPost(
        com.d4vram.feedvault.data.Highlight(
            id = id, postId = post.id, quote = "q$id", color = 0, createdAt = startOfToday - daysAgo * day + 1000,
            snoozedUntil = snoozedInDays?.let { startOfToday + it * day },
        ),
        post,
    )

    @Test fun highlights_of_today_archived_posts_and_snoozed_ones_stay_out() {
        val p = post(1, 30)
        val rows = listOf(hl(1, p, 0), hl(2, post(2, 30, archived = true), 5), hl(3, p, 5, snoozedInDays = 2), hl(4, p, 5))
        assertEquals(listOf(4L), MareaPicker.pickHighlights(rows, today, zone))
    }

    @Test fun due_highlights_come_first_and_the_day_brings_at_most_five() {
        val p = post(1, 30)
        val rows = (1L..9L).map { hl(it, p, 10) } + hl(20, p, 10, snoozedInDays = 0)
        val picked = MareaPicker.pickHighlights(rows, today, zone)
        assertEquals(MareaPicker.HIGHLIGHTS_DAILY, picked.size)
        assertEquals(20L, picked.first())
        assertEquals(picked, MareaPicker.pickHighlights(rows.reversed(), today, zone)) // mismo día = misma marea
    }
}
