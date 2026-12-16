package com.d4vram.feedvault.ui.organize

import com.d4vram.feedvault.data.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagMatchesTest {
    private val tags = listOf(Tag(1, "Android"), Tag(2, "linux"), Tag(3, "andamios"), Tag(4, "Kotlin"))

    @Test fun prefix_matches_come_first_and_ignore_case() {
        val r = tagMatches(tags, "AND")
        assertEquals(listOf("andamios", "Android"), r.list.map { it.name })
        assertNull(r.exact)
    }

    @Test fun exact_name_is_found_with_hash_and_spaces() {
        assertEquals(4L, tagMatches(tags, " #kotlin ").exact?.id)
    }

    @Test fun contains_match_after_prefix() {
        assertEquals(listOf("linux"), tagMatches(tags, "nu").list.map { it.name })
    }

    @Test fun blank_query_returns_nothing() {
        assertEquals(0, tagMatches(tags, "  ").list.size)
    }
}
