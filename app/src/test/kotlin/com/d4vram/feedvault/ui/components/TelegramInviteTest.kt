package com.d4vram.feedvault.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramInviteTest {
    private fun due(
        seen: Boolean = false, onboardingDone: Boolean = true, notesPending: Boolean = false,
        notesDay: Long = 0, today: Long = 100, posts: Int = 5,
    ) = telegramInviteDue(seen, onboardingDone, notesPending, notesDay, today, posts)

    @Test fun shows_with_enough_posts() = assertTrue(due())

    @Test fun waits_until_there_are_five_posts() = assertFalse(due(posts = 4))

    @Test fun never_shows_twice() = assertFalse(due(seen = true))

    @Test fun waits_for_the_introduction() = assertFalse(due(onboardingDone = false))

    @Test fun waits_while_the_release_notes_are_pending() = assertFalse(due(notesPending = true))

    @Test fun skips_the_day_the_release_notes_were_read() = assertFalse(due(notesDay = 100))

    @Test fun shows_the_day_after_the_release_notes() = assertTrue(due(notesDay = 99))
}
