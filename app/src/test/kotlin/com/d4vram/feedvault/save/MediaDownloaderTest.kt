package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.model.Network
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var downloader: MediaDownloader

    @Before fun setUp() {
        server.start()
        downloader = MediaDownloader(Http.client(), tmp.root)
    }

    @After fun tearDown() = server.shutdown()

    private fun image(type: String = "image/jpeg") = server.enqueue(MockResponse().setHeader("Content-Type", type).setBody(Buffer().write(ByteArray(64) { 1 })))
    private fun notFound() = server.enqueue(MockResponse().setResponseCode(404))
    private fun items(n: Int) = (0 until n).map { ExtractedMedia(MediaType.IMAGE, server.url("/m$it").toString()) }

    @Test fun three_images_one_404_saves_two_and_counts_one_failure() = runTest {
        image(); notFound(); image()
        val result = downloader.download(42, Network.WEB, items(3))
        assertEquals(1, result.failedCount)
        assertEquals(3, result.media.size)
        assertNull(result.media[1].localPath)
        assertEquals(2, result.media.count { it.localPath != null })
    }

    @Test fun files_land_in_post_folder_with_position_names() = runTest {
        image("image/jpeg"); image("image/png")
        val result = downloader.download(42, Network.WEB, items(2))
        assertEquals(listOf(File(tmp.root, "42/0.jpg").path, File(tmp.root, "42/1.png").path), result.media.map { it.localPath })
        assertEquals(listOf(0, 1), result.media.map { it.position })
        assertTrue(result.media.all { it.postId == 42L && File(it.localPath!!).length() == 64L })
    }

    @Test fun no_part_files_left_after_failure() = runTest {
        image()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(1024))).setBodyDelay(0, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val result = downloader.download(7, Network.WEB, items(2))
        assertEquals(1, result.failedCount)
        assertTrue(File(tmp.root, "7").listFiles()!!.none { it.name.endsWith(".part") })
    }
}
