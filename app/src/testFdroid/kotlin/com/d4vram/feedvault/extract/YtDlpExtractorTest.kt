package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class) // org.json de verdad
class YtDlpExtractorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val json = javaClass.getResource("/fixtures/ytdlp/tiktok.json")!!.readText()
    private val url = "https://www.tiktok.com/@tiktok/video/7502551047378832671?lang=en"

    @Test fun sort_option_caps_height_at_30_fps_h264() {
        assertEquals("res:720,fps:30,vcodec:h264", YtDlpExtractor.sortOption(720))
        assertEquals("res:360,fps:30,vcodec:h264", YtDlpExtractor.sortOption(360))
    }

    @Test fun handles_tiktok_videos_and_short_links_only() {
        assertTrue(YtDlpExtractor.handles(url))
        assertTrue(YtDlpExtractor.handles("https://vm.tiktok.com/ZMabc/"))
        assertTrue(YtDlpExtractor.handles("https://www.tiktok.com/t/ZT8abc/"))
        assertTrue(YtDlpExtractor.handles("https://www.tiktok.com/@tiktok/story/7502551047378832671"))
        assertFalse(YtDlpExtractor.handles("https://www.tiktok.com/@tiktok"))
        assertFalse(YtDlpExtractor.handles("https://www.tiktok.com/@tiktok/photo/7502551047378832671"))
        assertFalse(YtDlpExtractor.handles("https://example.com/video/1"))
    }

    @Test fun handles_instagram_and_facebook_reels_but_not_photo_posts() {
        assertTrue(YtDlpExtractor.handles("https://www.instagram.com/reel/DAbCdEfGhIj/?igsh=zz"))
        assertTrue(YtDlpExtractor.handles("https://www.instagram.com/reels/DAbCdEfGhIj/"))
        assertTrue(YtDlpExtractor.handles("https://www.instagram.com/instagram/reel/DAbCdEfGhIj/"))
        assertTrue("puede ser vídeo; si es foto responde el genérico", YtDlpExtractor.handles("https://www.instagram.com/p/DgfsMzmm5pY/"))
        assertTrue(YtDlpExtractor.handles("https://www.instagram.com/stories/instagram/3456789012345678901/?utm_source=ig_story_item_share"))
        assertFalse(YtDlpExtractor.handles("https://www.instagram.com/instagram/"))
        assertTrue(YtDlpExtractor.handles("https://www.facebook.com/reel/1129/?mibextid=rS40aB7S"))
        assertTrue(YtDlpExtractor.handles("https://m.facebook.com/watch/?v=1129"))
        assertTrue(YtDlpExtractor.handles("https://www.facebook.com/Meta/videos/1129/"))
        assertTrue(YtDlpExtractor.handles("https://www.facebook.com/share/r/1AbCdEf/"))
        assertTrue("la app comparte vídeos así", YtDlpExtractor.handles("https://www.facebook.com/share/p/1AbCdEf/"))
        assertTrue(YtDlpExtractor.handles("https://www.facebook.com/share/1AbCdEf/"))
        assertTrue(YtDlpExtractor.handles("https://fb.watch/abc123/"))
        assertFalse(YtDlpExtractor.handles("https://www.facebook.com/Meta/posts/1129"))
    }

    @Test fun handles_youtube_shorts_and_videos_not_channels() {
        assertTrue(YtDlpExtractor.handles("https://youtube.com/shorts/jNQXAC9IVRw?si=abc"))
        assertTrue(YtDlpExtractor.handles("https://www.youtube.com/watch?v=jNQXAC9IVRw"))
        assertTrue(YtDlpExtractor.handles("https://youtu.be/jNQXAC9IVRw"))
        assertTrue(YtDlpExtractor.handles("https://m.youtube.com/watch?v=jNQXAC9IVRw"))
        assertFalse(YtDlpExtractor.handles("https://www.youtube.com/@jawed"))
        assertFalse(YtDlpExtractor.handles("https://www.youtube.com/watch"))
    }

    @Test fun youtube_keeps_its_title_and_handle() {
        val json = javaClass.getResource("/fixtures/ytdlp/youtube.json")!!.readText()
        val post = parseYtDlpInfo(json, "https://youtu.be/jNQXAC9IVRw", listOf(tmp.newFile("v.mp4")))
        assertEquals(Network.YOUTUBE, post.network)
        assertEquals("Me at the zoo", post.title)
        assertEquals("@jawed", post.authorHandle)
        assertEquals("jawed", post.authorName)
        assertEquals(1114313512000L, post.publishedAt)
    }

    @Test fun tiktok_info_gives_text_author_date_and_the_video_file() {
        val video = tmp.newFile("7502551047378832671.mp4").apply { writeBytes(ByteArray(10)) }
        val post = parseYtDlpInfo(json, url, listOf(video))
        assertEquals(Network.TIKTOK, post.network)
        assertNull("el título de TikTok repite la descripción", post.title)
        assertTrue(post.text!!.startsWith("\"find your joy"))
        assertEquals("TikTok", post.authorName)
        assertEquals("@tiktok", post.authorHandle) // uploader_id es numérico
        assertEquals(1746823813000L, post.publishedAt)
        val media = post.media.single()
        assertEquals(MediaType.VIDEO, media.type)
        assertEquals(video.toURI().toString(), media.url)
        assertEquals(1080 to 1920, media.width to media.height)
        assertTrue(media.audioUrls.isEmpty())
        assertTrue(post.complete)
    }

    @Test fun separate_video_and_audio_go_together_for_the_muxer() {
        val video = tmp.newFile("x.f399.mp4").apply { writeBytes(ByteArray(10)) }
        val audio = tmp.newFile("x.f140.m4a").apply { writeBytes(ByteArray(20)) }
        val media = parseYtDlpInfo(json, url, listOf(audio, video)).media.single()
        assertEquals(video.toURI().toString(), media.url)
        assertEquals(listOf(audio.toURI().toString()), media.audioUrls)
    }

    @Test fun skipped_download_keeps_the_remote_video_for_the_downloader() {
        // «Descargar vídeos» apagado o «Solo con wifi» con datos: yt-dlp no baja nada y MediaDownloader decide.
        val info = org.json.JSONObject(json).put("url", "https://cdn.example.com/v.mp4").toString()
        val post = parseYtDlpInfo(info, url, emptyList(), downloaded = false)
        assertEquals("https://cdn.example.com/v.mp4", post.media.single().url)
        assertEquals(MediaType.VIDEO, post.media.single().type)
        assertTrue(post.complete)
    }

    @Test fun skipped_download_of_separate_video_and_audio_keeps_both_urls() {
        val formats = org.json.JSONArray()
            .put(org.json.JSONObject().put("vcodec", "avc1.64001F").put("acodec", "none").put("url", "https://cdn.example.com/v.mp4"))
            .put(org.json.JSONObject().put("vcodec", "none").put("acodec", "mp4a.40.2").put("url", "https://cdn.example.com/a.m4a"))
        val info = org.json.JSONObject(json).put("requested_formats", formats).toString()
        val media = parseYtDlpInfo(info, url, emptyList(), downloaded = false).media.single()
        assertEquals("https://cdn.example.com/v.mp4", media.url)
        assertEquals(listOf("https://cdn.example.com/a.m4a"), media.audioUrls)
    }

    @Test fun space_runs_become_paragraphs() =
        // TikTok no guarda saltos de línea: quien escribe los imita con espacios.
        assertEquals("Título 🦜.\n\nDescripción: algo.", tidyDescription("Título 🦜.                     Descripción: algo."))

    @Test fun numbered_emoji_items_start_a_new_paragraph() =
        assertEquals("Intro.\n\n1️⃣ Uno.\n\n2️⃣ Dos.", tidyDescription("Intro.                1️⃣ Uno. 2️⃣ Dos."))

    @Test fun trailing_hashtags_go_to_their_own_paragraph() =
        assertEquals("No paran de llegar\n\n#ceuta #viral", tidyDescription("No paran de llegar #ceuta #viral"))

    @Test fun real_line_breaks_and_single_spaces_are_kept() =
        assertEquals("Línea uno\nlínea  dos #a en medio", tidyDescription("Línea uno\nlínea  dos #a en medio"))

    @Test fun only_hashtags_stay_as_they_are() = assertEquals("#a #b", tidyDescription("#a #b"))

    @Test fun a_hash_glued_to_a_word_is_not_a_trailing_tag() = assertEquals("hola#x", tidyDescription("hola#x"))

    @Test fun video_over_size_cap_leaves_post_incomplete() {
        val post = parseYtDlpInfo(json, url, emptyList())
        assertTrue(post.media.isEmpty())
        assertFalse(post.complete)
        assertTrue(post.text != null)
    }

    @Test fun instagram_name_is_uploader_and_handle_is_channel() {
        // Sintético con la forma que da yt-dlp para un Reel: uploader_id numérico, channel = usuario.
        val info = """{"webpage_url":"https://www.instagram.com/reel/DAbCdEfGhIj/","title":"Video by instagram",
            "description":"Hola","uploader":"Instagram","uploader_id":"25025320","channel":"instagram","timestamp":1700000000}"""
        val post = parseYtDlpInfo(info, "https://www.instagram.com/reel/DAbCdEfGhIj/", listOf(tmp.newFile("a.mp4")))
        assertEquals(Network.INSTAGRAM, post.network)
        assertEquals("Instagram", post.authorName)
        assertEquals("@instagram", post.authorHandle)
        assertEquals("Hola", post.text)
        assertNull(post.title)
    }

    @Test fun short_error_keeps_only_the_error_line() {
        val raw = "WARNING: Your yt-dlp version (2025.11.12) is older than 90 days!\nWARNING: ffmpeg-location x does not exist!\n" +
            "ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required.\n"
        assertEquals("[Instagram] abc: Requested content is not available, rate-limit reached or login required.", shortError(raw))
        assertEquals("boom", shortError("boom\n"))
        assertEquals("yt-dlp failed", shortError(null))
    }
}
