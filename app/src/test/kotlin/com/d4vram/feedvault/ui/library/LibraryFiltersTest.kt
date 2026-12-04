package com.d4vram.feedvault.ui.library

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.components.PostUi
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFiltersTest {
    private fun item(id: Long, network: Network = Network.WEB, favorite: Boolean = false, categoryId: Long? = null) = PostUi(
        Post(
            id = id, canonicalUrl = "https://a.com/$id", originalUrl = "https://a.com/$id", network = network, title = null,
            text = "t", authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = id,
            status = SaveStatus.OK, failureReason = null, categoryId = categoryId, favorite = favorite,
        ),
        media = emptyList(), category = null,
    )

    private val items = listOf(item(1, Network.X, favorite = true), item(2, Network.REDDIT, categoryId = 7), item(3, Network.X))
    private val tags = mapOf(3L to setOf(9L))

    private fun ids(f: LibraryFilters) = items.filteredBy(f, tags).map { it.id }

    @Test fun no_filters_keeps_all() = assertEquals(listOf(1L, 2L, 3L), ids(LibraryFilters()))
    @Test fun favorites() = assertEquals(listOf(1L), ids(LibraryFilters(favoritesOnly = true)))
    @Test fun network() = assertEquals(listOf(1L, 3L), ids(LibraryFilters(network = Network.X)))
    @Test fun category() = assertEquals(listOf(2L), ids(LibraryFilters(categoryId = 7)))
    @Test fun tag() = assertEquals(listOf(3L), ids(LibraryFilters(tagId = 9)))
    @Test fun filters_combine() = assertEquals(emptyList<Long>(), ids(LibraryFilters(favoritesOnly = true, tagId = 9)))
}
