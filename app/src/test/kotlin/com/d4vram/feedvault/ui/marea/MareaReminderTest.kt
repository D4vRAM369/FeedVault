package com.d4vram.feedvault.ui.marea

import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class MareaReminderTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 4, h, m, 0, 0, zone)

    @Test fun later_today() = assertEquals(Duration.ofHours(2), MareaReminder.initialDelay(at(7, 0), 9 * 60))

    @Test fun already_passed_goes_to_tomorrow() = assertEquals(Duration.ofHours(23), MareaReminder.initialDelay(at(10, 0), 9 * 60))

    @Test fun exactly_now_goes_to_tomorrow() = assertEquals(Duration.ofDays(1), MareaReminder.initialDelay(at(9, 0), 9 * 60))

    /** Cambio de hora (29 mar 2026 en Madrid, 2:00 → 3:00): las 9:00 siguen siendo las 9:00 locales. */
    @Test fun daylight_saving_day_keeps_local_time() {
        val before = ZonedDateTime.of(2026, 3, 28, 22, 0, 0, 0, zone)
        assertEquals(Duration.ofHours(10), MareaReminder.initialDelay(before, 9 * 60))
    }

    @Test fun reminder_days_round_trip_through_bits() {
        val days = setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)
        assertEquals(days, com.d4vram.feedvault.Reminder.bitsToDays(com.d4vram.feedvault.Reminder.daysToBits(days)))
        assertEquals(0b1111111, com.d4vram.feedvault.Reminder.daysToBits(com.d4vram.feedvault.Reminder().days))
    }
}
