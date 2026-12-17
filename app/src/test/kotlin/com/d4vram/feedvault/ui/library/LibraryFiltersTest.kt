package com.d4vram.feedvault.ui.library

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.components.PostUi
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFiltersTest {
    private fun item(id: Long, network: Network = Network.WEB, favorite: Boolean = false, categoryId: Long? = null, archived: Boolean = false, status: SaveStatus = SaveStatus.OK) = PostUi(
        Post(
            id = id, canonicalUrl = "https://a.com/$id", originalUrl = "https://a.com/$id", network = network, title = null,
            text = "t", authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = id,
            status = status, failureReason = null, categoryId = categoryId, favorite = favorite, archived = archived,
        ),
        media = emptyList(), category = null,
    )

    private val items = listOf(item(1, Network.X, favorite = true), item(2, Network.REDDIT, categoryId = 7), item(3, Network.X), item(4, Network.X, favorite = true, archived = true))
    private val tags = mapOf(3L to setOf(9L))

    private fun ids(f: LibraryFilters) = items.filteredBy(f, tags).map { it.id }

    @Test fun no_filters_keeps_all() = assertEquals(listOf(1L, 2L, 3L), ids(LibraryFilters()))
    @Test fun favorites() = assertEquals(listOf(1L), ids(LibraryFilters(favoritesOnly = true)))
    @Test fun network() = assertEquals(listOf(1L, 3L), ids(LibraryFilters(network = Network.X)))
    @Test fun category() = assertEquals(listOf(2L), ids(LibraryFilters(categoryId = 7)))
    @Test fun uncategorized() = assertEquals(listOf(1L, 3L), ids(LibraryFilters(categoryId = LibraryFilters.UNCATEGORIZED)))
    @Test fun tag() = assertEquals(listOf(3L), ids(LibraryFilters(tagId = 9)))
    @Test fun archived_hidden_by_default_and_shown_with_its_filter() {
        assertEquals(listOf(4L), ids(LibraryFilters(archivedOnly = true)))
        assertEquals(listOf(4L), ids(LibraryFilters(archivedOnly = true, favoritesOnly = true)))
    }
    @Test fun incomplete_keeps_partial_and_failed_but_not_archived() {
        val mixed = listOf(item(1), item(2, status = SaveStatus.PARTIAL), item(3, status = SaveStatus.FAILED), item(4, status = SaveStatus.PENDING), item(5, status = SaveStatus.FAILED, archived = true))
        assertEquals(listOf(2L, 3L), mixed.filteredBy(LibraryFilters(incompleteOnly = true), emptyMap()).map { it.id })
    }
    @Test fun rescued_keeps_posts_whose_original_is_gone() {
        val mixed = listOf(item(1), item(2).let { it.copy(post = it.post.copy(goneAt = 5)) })
        assertEquals(listOf(2L), mixed.filteredBy(LibraryFilters(rescuedOnly = true), emptyMap()).map { it.id })
    }
    @Test fun missing_tag_filter_is_dropped_and_the_rest_kept() {
        val f = LibraryFilters(tagId = 9, favoritesOnly = true)
        assertEquals(f, f.withExistingTag(setOf(9L, 4L)))
        assertEquals(LibraryFilters(favoritesOnly = true), f.withExistingTag(setOf(4L)))
    }
    @Test fun filters_combine() = assertEquals(emptyList<Long>(), ids(LibraryFilters(favoritesOnly = true, tagId = 9)))
}
