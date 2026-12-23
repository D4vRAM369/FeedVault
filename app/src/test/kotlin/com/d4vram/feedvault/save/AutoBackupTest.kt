package com.d4vram.feedvault.save

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoBackupTest {
    private fun name(day: Int) = AutoBackup.fileName(LocalDateTime.of(2026, 12, day, 9, 5, 7))

    @Test fun fileNameSortsChronologically() {
        assertEquals("FeedVault-auto-2026-12-03_090507.zip", name(3))
    }

    @Test fun keepsNewestAndDeletesOldest() {
        val names = listOf(name(4), name(1), name(3), name(2))
        assertEquals(listOf(name(1)), AutoBackup.toDelete(names, keep = 3))
    }

    @Test fun neverTouchesOtherFiles() {
        val names = listOf(name(1), name(2), "FeedVault-2026-12-01.zip", "notes.txt", "FeedVault-auto-x.txt")
        assertEquals(listOf(name(1)), AutoBackup.toDelete(names, keep = 1))
    }

    @Test fun keepBelowOneStillKeepsTheNewest() {
        assertEquals(listOf(name(1)), AutoBackup.toDelete(listOf(name(1), name(2)), keep = 0))
    }

    @Test fun nothingToDeleteUnderTheLimit() {
        assertEquals(emptyList<String>(), AutoBackup.toDelete(listOf(name(1), name(2)), keep = 3))
    }

    @Test fun partialCopiesDoNotCountAndAreCleanedUp() {
        // Un FeedVault-part- es una copia que no terminó (proceso muerto a mitad): ni cuenta para «conservar» ni se queda.
        val part = AutoBackup.partName(LocalDateTime.of(2026, 12, 5, 9, 5, 7))
        assertEquals("FeedVault-part-2026-12-05_090507.zip", part)
        assertEquals(listOf(part), AutoBackup.toDelete(listOf(name(1), name(2), part), keep = 2))
    }
}
