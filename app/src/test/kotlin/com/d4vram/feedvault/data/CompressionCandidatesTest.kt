package com.d4vram.feedvault.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CompressionCandidatesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao
    private lateinit var mediaRoot: File
    private lateinit var vault: VaultRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java).allowMainThreadQueries().build()
        dao = db.postDao()
        mediaRoot = tmp.newFolder("media")
        vault = VaultRepository(dao, mediaRoot)
    }

    @After fun tearDown() = db.close()

    /** Post con un medio de [bytes] bytes; [writeFile] = false deja la ruta en Room sin archivo. */
    private suspend fun post(url: String, type: MediaType, bytes: Int, writeFile: Boolean = true): Long {
        val id = dao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = url, network = Network.X, title = url, text = null, authorName = null,
                authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = 1, status = SaveStatus.OK,
                failureReason = null, categoryId = null,
            ),
        )
        val path = "$id/0.mp4"
        if (writeFile) File(mediaRoot, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }
        dao.replaceMedia(id, listOf(Media(postId = id, type = type, localPath = path, sourceUrl = "s", width = 1, height = 1, durationMs = null, position = 0)))
        return id
    }

    @Test fun lists_posts_with_video_biggest_first() = runTest {
        val small = post("https://x.com/1", MediaType.VIDEO, 10)
        val big = post("https://x.com/2", MediaType.VIDEO, 30)
        post("https://x.com/3", MediaType.IMAGE, 50)
        assertEquals(listOf(big, small), vault.compressionCandidates { true }.map { it.postId })
    }

    @Test fun already_compressed_is_done_and_keeps_its_size() = runTest {
        post("https://x.com/1", MediaType.VIDEO, 100)
        val item = vault.compressionCandidates { false }.single()
        assertTrue(item.done)
        assertEquals(100L, item.estimated)
    }

    @Test fun compressible_estimates_55_percent() = runTest {
        post("https://x.com/1", MediaType.VIDEO, 100)
        val item = vault.compressionCandidates { true }.single()
        assertFalse(item.done)
        assertEquals(55L, item.estimated)
    }

    @Test fun missing_file_does_not_count() = runTest {
        post("https://x.com/1", MediaType.VIDEO, 100, writeFile = false)
        assertTrue(vault.compressionCandidates { true }.isEmpty())
    }

    @Test fun rejected_before_is_done_and_not_worth_it() = runTest {
        val id = post("https://x.com/1", MediaType.VIDEO, 100)
        val video = File(mediaRoot, "$id/0.mp4")
        com.d4vram.feedvault.save.CompressionMath.skipMarker(video).apply { writeBytes(ByteArray(0)); setLastModified(video.lastModified() + 1000) }
        val item = vault.compressionCandidates { false }.single()
        assertTrue(item.done)
        assertTrue(item.notWorthIt)
    }
}
