package com.d4vram.feedvault.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramInviteTest {
    private fun due(
        opened: Boolean = false, onboardingDone: Boolean = true, direct: Boolean = false, posts: Int = 5,
        shown: Int = 0, lastDay: Long = 0, today: Long = 100,
    ) = telegramInviteDue(opened, onboardingDone, direct, posts, shown, lastDay, today)

    @Test fun shows_with_enough_posts() = assertTrue(due())

    @Test fun waits_until_there_are_five_posts() = assertFalse(due(posts = 4))

    @Test fun waits_for_the_introduction() = assertFalse(due(onboardingDone = false))

    @Test fun does_not_interrupt_a_direct_entry() = assertFalse(due(direct = true))

    @Test fun stops_once_the_group_was_opened() = assertFalse(due(opened = true, shown = 1, lastDay = 0))

    @Test fun waits_two_weeks_before_a_reminder() = assertFalse(due(shown = 1, lastDay = 87))

    @Test fun reminds_after_two_weeks() = assertTrue(due(shown = 1, lastDay = 86))

    @Test fun reminds_a_second_time() = assertTrue(due(shown = 2, lastDay = 86))

    @Test fun never_shows_a_fourth_time() = assertFalse(due(shown = 3, lastDay = 0))

    @Test fun release_notes_wait_until_the_invitation_is_decided() = assertFalse(releaseNotesDue(pending = true, invite = null))

    @Test fun release_notes_wait_behind_the_invitation() = assertFalse(releaseNotesDue(pending = true, invite = true))

    @Test fun release_notes_follow_the_invitation() = assertTrue(releaseNotesDue(pending = true, invite = false))

    @Test fun release_notes_already_read_do_not_come_back() = assertFalse(releaseNotesDue(pending = false, invite = false))
}
