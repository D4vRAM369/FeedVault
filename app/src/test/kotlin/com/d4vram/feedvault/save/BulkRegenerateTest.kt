package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertEquals
import org.junit.Test

class BulkRegenerateTest {
    private fun item(id: Long, status: SaveStatus, network: Network = Network.X, path: String? = "$id/0.jpg", reason: String? = null, deadFails: Int = 0) = PostWithMedia(
        Post(
            id = id, canonicalUrl = "https://x.com/a/status/$id", originalUrl = "https://x.com/a/status/$id", network = network,
            title = null, text = null, authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
            savedAt = 0, status = status, failureReason = reason, categoryId = null, deadFails = deadFails,
        ),
        listOf(Media(postId = id, type = MediaType.IMAGE, localPath = path, sourceUrl = "u", width = null, height = null, durationMs = null, position = 0)),
    )

    private val items = listOf(
        item(1, SaveStatus.OK),
        item(2, SaveStatus.PARTIAL),
        item(3, SaveStatus.FAILED),
        item(4, SaveStatus.OK, path = null), // medio que no se bajó
        item(5, SaveStatus.OK, path = "5/gone.jpg"), // archivo borrado
        item(6, SaveStatus.PENDING),
        item(7, SaveStatus.PARTIAL, network = Network.LOCAL),
        item(8, SaveStatus.PARTIAL, network = Network.QUORA), // solo la captura visible lo completa
        item(9, SaveStatus.FAILED, reason = "HTTP 404"), // sin salida
        item(10, SaveStatus.PARTIAL, reason = REASON_EMPTY_PAGE), // sin salida
        item(11, SaveStatus.FAILED, reason = "HTTP 429"), // demasiadas peticiones: mañana puede ir
        item(12, SaveStatus.FAILED, reason = "HTTP 503"),
        item(13, SaveStatus.FAILED, reason = "HTTP 404", deadFails = 3), // ya falló 3 veces sin salida
        item(14, SaveStatus.FAILED, reason = "HTTP 503", deadFails = 3), // no cuenta: no era sin salida
    )
    private val exists: (String) -> Boolean = { it != "5/gone.jpg" }

    @Test fun default_picks_only_posts_with_something_to_fix() =
        assertEquals(listOf(2L, 3L, 4L, 5L, 11L, 12L, 14L), BulkRegenerate.candidates(items, all = false, exists))

    @Test fun all_still_skips_local_pending_and_three_times_dead() =
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 9L, 10L, 11L, 12L, 14L), BulkRegenerate.candidates(items, all = true, exists))

    @Test fun skipped_are_counted_for_the_dialog() {
        assertEquals(3, BulkRegenerate.skippedCount(items, all = false, exists)) // 9, 10 y 13
        assertEquals(1, BulkRegenerate.skippedCount(items, all = true, exists)) // solo 13
    }

    @Test fun quora_is_counted_apart_and_never_queued() =
        assertEquals(1, BulkRegenerate.captureOnly(items, all = true, exists))
}
