package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class) // org.json de verdad
class InstagramExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: InstagramExtractor

    @Before fun setUp() {
        server.start()
        extractor = InstagramExtractor(Http.client(), server.url("/").toString().trimEnd('/'))
    }
    @After fun tearDown() = server.shutdown()

    private fun fixture(name: String) = javaClass.getResource("/fixtures/instagram/$name")!!.readText()

    @Test fun handles_posts_and_reels_not_profiles_or_stories() {
        assertTrue(extractor.canHandle("https://www.instagram.com/reel/DAbCdEfGhIj/?igsh=zz"))
        assertTrue(extractor.canHandle("https://www.instagram.com/p/DAbCdEfGhIj/"))
        assertTrue(extractor.canHandle("https://www.instagram.com/instagram/reel/DAbCdEfGhIj/"))
        assertEquals("DAbCdEfGhIj", InstagramExtractor.code("https://instagram.com/reels/DAbCdEfGhIj"))
        assertFalse(extractor.canHandle("https://www.instagram.com/instagram/"))
        assertFalse(extractor.canHandle("https://www.instagram.com/stories/instagram/3456789012345678901/"))
        assertFalse(extractor.canHandle("https://example.com/p/DAbCdEfGhIj/"))
    }

    @Test fun reel_gives_video_caption_and_handle_from_embed_page() = runTest {
        server.enqueue(MockResponse().setBody(fixture("embed_reel.html")))
        val post = extractor.extract("https://www.instagram.com/reel/DAbCdEfGhIj/?igsh=zz")
        val request = server.takeRequest()
        assertEquals("/p/DAbCdEfGhIj/embed/captioned/", request.path)
        assertEquals(ThreadsExtractor.USER_AGENT, request.getHeader("User-Agent")) // dice quién es, no finge navegador
        assertEquals(Network.INSTAGRAM, post.network)
        assertEquals("Hola \"mundo\" 😬\nsegunda línea", post.text)
        assertEquals("@instagram", post.authorHandle)
        assertNull(post.publishedAt)
        val video = post.media.single()
        assertEquals(MediaType.VIDEO, video.type)
        assertEquals("https://scontent.cdninstagram.com/o1/v/reel.mp4", video.url)
        assertEquals(1080 to 1920, video.width to video.height)
        assertTrue(post.complete)
    }

    @Test fun carousel_keeps_every_photo_and_video_in_order() {
        val post = parseInstagramEmbed(fixture("embed_carousel.html"))!!
        assertEquals(listOf(MediaType.IMAGE, MediaType.VIDEO), post.media.map { it.type })
        assertEquals("https://scontent.cdninstagram.com/v/1.jpg", post.media[0].url)
        assertNull(post.text)
    }

    @Test fun single_photo_without_context_json_comes_from_the_html() {
        // Desde 2026-12 una foto suelta llega con contextJSON null: foto y pie siguen en el HTML (error #50).
        val post = parseInstagramEmbed(fixture("embed_photo_html.html"))!!
        assertEquals("Primera línea & emoji 😂\n\nSegundo párrafo con #gta6", post.text)
        assertEquals("@instagram", post.authorHandle)
        val photo = post.media.single()
        assertEquals(MediaType.IMAGE, photo.type)
        assertEquals("https://scontent.cdninstagram.com/v/photo_1080.jpg?stp=s1080&oh=1", photo.url)
        assertTrue(post.complete)
    }

    @Test fun carousel_from_the_html_is_incomplete_so_yt_dlp_tries() {
        val html = fixture("embed_photo_html.html").replace("\"isSidecar\":false", "\"isSidecar\":true")
        assertFalse(parseInstagramEmbed(html)!!.complete)
    }

    @Test fun reel_without_video_url_keeps_the_cover_but_is_incomplete() {
        // Instagram a veces da el reel en la página de incrustar sin el vídeo: queda la portada y yt-dlp debe intentarlo.
        val html = fixture("embed_reel.html").replace(""" \"video_url\": \"https://scontent.cdninstagram.com/o1/v/reel.mp4\",""", "")
        val post = parseInstagramEmbed(html)!!
        assertEquals(listOf(MediaType.IMAGE), post.media.map { it.type })
        assertFalse(post.complete)
    }

    @Test fun unavailable_post_fails_so_the_registry_tries_the_next() = runTest {
        server.enqueue(MockResponse().setBody(fixture("embed_unavailable.html")))
        try {
            extractor.extract("https://www.instagram.com/p/DAbCdEfGhIj/")
            fail("debía fallar")
        } catch (e: ExtractionException) {
            assertTrue(e.message!!.contains("without post"))
        }
    }
}
