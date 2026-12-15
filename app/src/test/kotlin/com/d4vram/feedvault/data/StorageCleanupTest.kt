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
class StorageCleanupTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao
    private lateinit var root: File
    private lateinit var cache: File
    private lateinit var cleanup: StorageCleanup

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = db.postDao()
        root = tmp.newFolder("media").canonicalFile
        cache = tmp.newFolder("cache").canonicalFile
        cleanup = StorageCleanup(db, root, cache)
    }

    @After fun tearDown() = db.close()

    private suspend fun post(name: String, network: Network = Network.X, status: SaveStatus = SaveStatus.OK): Long {
        val url = "https://example.org/$name"
        return dao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = url, network = network, title = name, text = "body",
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null,
                savedAt = 1, status = status, failureReason = null, categoryId = null, favorite = true, note = "note",
            ),
        )
    }

    private fun media(id: Long, position: Int = 0, type: MediaType = MediaType.VIDEO, bytes: Int = 10): Media {
        val path = "$id/$position.bin"
        File(root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }
        return Media(
            postId = id, type = type, localPath = path, sourceUrl = "https://example.org/$path",
            width = null, height = null, durationMs = null, position = position,
        )
    }

    @Test fun removing_video_preserves_post_metadata_sources_and_other_media() = runTest {
        val id = post("mixed")
        val post = dao.getById(id)!!
        dao.replaceMedia(id, listOf(media(id), media(id, 1, MediaType.IMAGE, 6), media(id, 2, MediaType.GIF, 7)))
        val before = dao.mediaFor(id)
        val groups = cleanup.scan().groups
        assertEquals(listOf(13L, 10L), groups.map { it.bytes })
        val selected = groups.single { it.video }.copies
        assertEquals(10L, cleanup.remove(selected))
        assertFalse(File(root, "$id/0.bin").exists())
        assertEquals(post.copy(status = SaveStatus.PARTIAL), dao.getById(id))
        assertEquals(listOf(before.first().copy(localPath = null)) + before.drop(1), dao.mediaFor(id))
        assertEquals(0L, cleanup.remove(selected))
        assertEquals(13L, cleanup.remove(cleanup.scan().groups.single().copies))
        assertTrue(cleanup.scan().groups.isEmpty())
    }

    @Test fun scan_excludes_imports_pending_posts_and_missing_files() = runTest {
        val local = post("local", Network.LOCAL)
        val imported = post("imported")
        val pending = post("pending", status = SaveStatus.PENDING)
        val missing = post("missing")
        val downloaded = post("downloaded")
        dao.replaceMedia(local, listOf(media(local)))
        dao.replaceMedia(imported, listOf(media(imported).copy(sourceUrl = "file:///cache/ytdlp/shared/video.mp4")))
        dao.replaceMedia(pending, listOf(media(pending)))
        dao.replaceMedia(missing, listOf(media(missing)))
        assertTrue(File(root, "$missing/0.bin").delete())
        val source = "file:///cache/ytdlp/12345678-1234-1234-1234-123456789abc/video.mp4"
        dao.replaceMedia(downloaded, listOf(media(downloaded).copy(sourceUrl = source)))
        assertEquals(listOf(downloaded), cleanup.scan().groups.map { it.post.id })
    }

    @Test fun stale_scan_skips_replaced_files_changed_sources_and_active_posts() = runTest {
        val ids = listOf("file", "source", "busy", "shared").map { post(it) }
        ids.forEach { dao.replaceMedia(it, listOf(media(it))) }
        val selection = cleanup.scan().groups.flatMap { it.copies }
        assertEquals(4, selection.size)
        File(root, "${ids[0]}/0.bin").appendText("new")
        val old = dao.mediaFor(ids[1]).single()
        dao.replaceMedia(ids[1], listOf(old.copy(sourceUrl = "https://example.org/new")))
        dao.setStatus(ids[2], SaveStatus.PENDING, null)
        val shared = dao.mediaFor(ids[3]).single()
        dao.replaceMedia(ids[3], listOf(shared, shared.copy(id = 0, position = 1)))
        assertEquals(0L, cleanup.remove(selection))
        ids.forEach { id ->
            assertTrue(File(root, "$id/0.bin").isFile)
            assertTrue(dao.mediaFor(id).all { it.localPath == "$id/0.bin" })
            assertEquals(if (id == ids[2]) SaveStatus.PENDING else SaveStatus.OK, dao.getById(id)!!.status)
        }
    }

    @Test fun clears_only_selected_stale_partials_and_exports_that_have_not_changed() = runTest {
        fun oldFile(parent: File, path: String) = File(parent, path).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(7))
            assertTrue(setLastModified(System.currentTimeMillis() - 48 * 60 * 60 * 1000L))
        }
        val partial = oldFile(root, "1/video.part")
        val export = oldFile(cache, "share/export.json")
        val unselected = oldFile(cache, "share/other.csv")
        val fresh = File(root, "1/current.part").apply { writeText("busy") }
        val saved = oldFile(root, "1/photo.jpg")
        val update = oldFile(cache, "update/app.apk")
        val files = cleanup.scan().temporary
        assertEquals(setOf(partial, export, unselected), files.map { it.file }.toSet())
        export.appendText("new")
        assertEquals(7L, cleanup.clearTemporary(files.filterNot { it.file == unselected }))
        assertFalse(partial.exists())
        assertTrue(listOf(export, unselected, fresh, saved, update).all { it.isFile })
    }

    @Test fun restoring_without_video_keeps_the_image_and_text() = runTest {
        val id = post("restore")
        dao.replaceMedia(id, listOf(media(id), media(id, 1, MediaType.IMAGE)))
        val original = dao.getById(id)!!
        val video = cleanup.scan().groups.single { it.video }.copies
        dao.trash(id, 100L)
        assertTrue(cleanup.scan().groups.isEmpty())
        assertEquals(0L, cleanup.remove(video))
        assertEquals(10L, cleanup.remove(video, fromTrash = true))
        dao.restore(id)
        assertEquals(original.copy(status = SaveStatus.PARTIAL), dao.getById(id))
        assertEquals(listOf(null, "$id/1.bin"), dao.mediaFor(id).map { it.localPath })
    }
}
