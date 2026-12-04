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
}
