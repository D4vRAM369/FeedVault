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
        assertEquals(listOf("42/0.jpg", "42/1.png"), result.media.map { it.localPath })
        assertEquals(listOf(0, 1), result.media.map { it.position })
        assertTrue(result.media.all { it.postId == 42L && downloader.file(it.localPath!!).length() == 64L })
    }

    @Test fun video_gets_first_existing_audio_muxed_in() = runTest {
        val calls = mutableListOf<String>()
        val muxing = MediaDownloader(Http.client(), tmp.root, muxer = { video, audio, out ->
            calls += "${video.name}+${audio.name}"
            out.writeBytes(video.readBytes() + audio.readBytes()); true
        })
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(ByteArray(10))))
        notFound()
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(ByteArray(5))))
        val item = ExtractedMedia(MediaType.VIDEO, server.url("/v").toString(), audioUrls = listOf(server.url("/a1").toString(), server.url("/a2").toString()))
        val result = muxing.download(9, Network.REDDIT, listOf(item))
        assertEquals(listOf("0.mp4+0-audio.mp4"), calls)
        assertEquals("9/0.mp4", result.media.single().localPath)
        assertEquals(15L, muxing.file("9/0.mp4").length())
        assertEquals(listOf("0.mp4"), File(tmp.root, "9").list()!!.toList())
    }

    @Test fun no_part_files_left_after_failure() = runTest {
        image()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(1024))).setBodyDelay(0, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val result = downloader.download(7, Network.WEB, items(2))
        assertEquals(1, result.failedCount)
        assertTrue(File(tmp.root, "7").listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test fun non_http_url_counts_as_failure_without_throwing() = runTest {
        val result = downloader.download(3, Network.WEB, listOf(ExtractedMedia(MediaType.IMAGE, "data:image/png;base64,AAAA")))
        assertEquals(1, result.failedCount)
    }

    @Test fun media_over_size_cap_fails_and_leaves_no_file() = runTest {
        image() // 64 bytes
        val result = MediaDownloader(Http.client(), tmp.root, maxBytes = 10).download(5, Network.WEB, items(1))
        assertEquals(1, result.failedCount)
        assertTrue(File(tmp.root, "5").listFiles().orEmpty().isEmpty())
    }

    @Test fun regenerate_keeps_saved_files_and_only_downloads_the_missing_one() = runTest {
        image(); notFound()
        val first = downloader.download(7, Network.WEB, items(2)).media
        assertNull(first[1].localPath)
        image() // solo se pide la segunda: la primera ya está en disco (aunque su URL del CDN haya cambiado)
        val kept = first.mapNotNull { m -> m.localPath?.let { m.position to (m.type to it) } }.toMap()
        val again = downloader.download(7, Network.WEB, items(2).map { it.copy(url = it.url + "?sig=new") }, kept = kept)
        assertEquals(first[0].localPath, again.media[0].localPath)
        assertEquals(1, again.keptCount)
        assertEquals(0, again.failedCount)
        assertEquals(3, server.requestCount)
    }

    @Test fun failed_redownload_keeps_previous_file() = runTest {
        image()
        val first = downloader.download(9, Network.WEB, items(1)).media.single().localPath!!
        notFound()
        val again = downloader.download(9, Network.WEB, items(1), existing = mapOf(items(1).single().url to first))
        assertEquals(0, again.failedCount)
        assertEquals(first, again.media.single().localPath)
        assertTrue(downloader.file(first).exists())
    }

    @Test fun local_file_from_video_tool_is_moved_with_its_audio() = runTest {
        val root = tmp.newFolder("ytdlp")
        val video = File(root, "x/1.f1.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }
        val audio = File(root, "x/1.f2.m4a").apply { writeBytes(ByteArray(4)) }
        val muxing = MediaDownloader(Http.client(), File(tmp.root, "media"), localRoot = root, muxer = { v, a, out ->
            out.writeBytes(v.readBytes() + a.readBytes()); true
        })
        val item = ExtractedMedia(MediaType.VIDEO, video.toURI().toString(), audioUrls = listOf(audio.toURI().toString()))
        val path = muxing.download(3, Network.TIKTOK, listOf(item)).media.single().localPath!!
        assertEquals("3/0.mp4", path)
        assertEquals(14L, muxing.file(path).length())
        assertTrue(!video.exists() && !audio.exists())
    }

    @Test fun local_file_outside_video_tool_folder_is_refused() = runTest {
        val secret = tmp.newFile("feedvault.db").apply { writeBytes(ByteArray(8)) }
        val guarded = MediaDownloader(Http.client(), File(tmp.root, "media"), localRoot = tmp.newFolder("ytdlp"))
        val result = guarded.download(4, Network.WEB, listOf(ExtractedMedia(MediaType.IMAGE, secret.toURI().toString())))
        assertEquals(1, result.failedCount)
        assertTrue(secret.exists())
        // sin localRoot (play) tampoco
        assertEquals(1, downloader.download(4, Network.WEB, listOf(ExtractedMedia(MediaType.IMAGE, secret.toURI().toString()))).failedCount)
    }

    private fun videoAndImage() = listOf(ExtractedMedia(MediaType.VIDEO, server.url("/v").toString()), ExtractedMedia(MediaType.IMAGE, server.url("/i").toString()))

    @Test fun wifi_only_on_mobile_data_defers_video_as_a_failure_and_keeps_images() = runTest {
        image()
        val result = MediaDownloader(Http.client(), tmp.root, videoPolicy = { VideoPolicy.DEFER }).download(7, Network.X, videoAndImage())
        assertEquals(1, result.failedCount) // PARCIAL: «Regenerar medios» lo baja luego con wifi
        assertEquals(null, result.media[0].localPath)
        assertEquals("7/1.jpg", result.media[1].localPath)
        assertEquals(1, server.requestCount) // el vídeo ni se pidió
    }

    @Test fun videos_off_skips_video_without_failing() = runTest {
        image()
        val result = MediaDownloader(Http.client(), tmp.root, videoPolicy = { VideoPolicy.SKIP }).download(8, Network.X, videoAndImage())
        assertEquals(0, result.failedCount)
        assertEquals(null, result.media[0].localPath)
        assertEquals(1, server.requestCount)
    }
}
