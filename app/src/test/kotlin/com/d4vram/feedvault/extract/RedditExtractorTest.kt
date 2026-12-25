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

/** org.json es de Android: Robolectric pone la implementación real en la JVM. */
@RunWith(RobolectricTestRunner::class)
class RedditExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: RedditExtractor
    private val postUrl = "https://www.reddit.com/r/prueba/comments/abc/titulo/"

    @Before fun setUp() {
        server.start()
        extractor = RedditExtractor(Http.client(), server.url("/").toString().trimEnd('/'))
    }
    @After fun tearDown() = server.shutdown()

    private fun serveFixture(name: String) = server.enqueue(
        MockResponse().setHeader("Content-Type", "application/json")
            .setBody(javaClass.getResource("/fixtures/reddit/$name")!!.readText()),
    )

    private suspend fun assertFails(block: suspend () -> Unit) {
        try { block(); fail("se esperaba ExtractionException") } catch (_: ExtractionException) {}
    }

    @Test fun can_handle_comment_urls() {
        assertTrue(extractor.canHandle("https://reddit.com/r/a/comments/abc/t"))
        assertTrue(extractor.canHandle("https://redd.it/abc"))
        assertTrue(extractor.canHandle("https://www.reddit.com/r/a/s/CODE"))
        assertTrue(extractor.canHandle("https://old.reddit.com/r/a/comments/abc/t"))
        assertFalse(extractor.canHandle("https://reddit.com/r/a"))
        assertFalse(extractor.canHandle("https://example.com/r/a/comments/abc"))
    }

    @Test fun request_path() = runTest {
        serveFixture("self_post.json")
        extractor.extract(postUrl)
        assertEquals("/comments/abc/.json?raw_json=1&limit=1&depth=1", server.takeRequest().path)
    }

    @Test fun redd_it_uses_id_directly() = runTest {
        serveFixture("self_post.json")
        val post = extractor.extract("https://redd.it/abc")
        assertEquals("/comments/abc/.json?raw_json=1&limit=1&depth=1", server.takeRequest().path)
        assertEquals("https://www.reddit.com/r/prueba/comments/abc/titulo/", post.resolvedUrl) // para deduplicar con el enlace largo
    }

    @Test fun flair_drops_custom_emoji_codes() = runTest {
        serveFixture("self_post.json")
        assertEquals("Pregunta", extractor.extract(postUrl).flair)
        assertEquals("Meme del día", RedditExtractor.flair(":kek:  Meme del día :fire:"))
        assertEquals(null, RedditExtractor.flair(":solo_emoji:"))
        assertEquals(null, RedditExtractor.flair(""))
    }

    @Test fun short_link_is_followed() = runTest {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/r/prueba/comments/abc/titulo/?share_id=x&utm_source=share"))
        server.enqueue(MockResponse().setBody("<html>post</html>"))
        serveFixture("self_post.json")
        val post = extractor.extract("https://www.reddit.com/r/prueba/s/CODE")
        assertEquals("/r/prueba/s/CODE", server.takeRequest().path)
        server.takeRequest()
        assertEquals("/comments/abc/.json?raw_json=1&limit=1&depth=1", server.takeRequest().path)
        assertEquals("https://www.reddit.com/r/prueba/comments/abc/titulo/", post.resolvedUrl)
    }

    @Test fun short_link_not_resolving_to_a_post_throws() = runTest {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/login"))
        server.enqueue(MockResponse().setBody("<html>login</html>"))
        assertFails { extractor.extract("https://www.reddit.com/r/prueba/s/CODE") }
    }

    @Test fun share_link_resolves_to_the_post_url() = runTest {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/r/prueba/comments/abc/titulo/?share_id=x"))
        server.enqueue(MockResponse().setResponseCode(403)) // la página puede estar bloqueada: basta con saber adónde lleva
        assertEquals("https://www.reddit.com/r/prueba/comments/abc/titulo/", extractor.resolveShareLink("https://www.reddit.com/r/prueba/s/CODE"))
    }

    @Test fun share_link_that_does_not_lead_to_a_post_is_not_resolved() = runTest {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/r/prueba/"))
        server.enqueue(MockResponse().setBody("<html></html>"))
        assertNull(extractor.resolveShareLink("https://www.reddit.com/r/prueba/s/CODE"))
        server.shutdown() // sin red
        assertNull(extractor.resolveShareLink("https://www.reddit.com/r/prueba/s/CODE"))
    }

    @Test fun only_share_links_are_resolved() = runTest {
        assertNull(extractor.resolveShareLink(postUrl))
        assertNull(extractor.resolveShareLink("https://pin.it/abc"))
        assertEquals(0, server.requestCount)
    }

    @Test fun self_post() = runTest {
        serveFixture("self_post.json")
        val post = extractor.extract(postUrl)
        assertEquals(Network.REDDIT, post.network)
        assertEquals("Título del post", post.title)
        assertEquals("Cuerpo con **markdown** & acentos.\n\n> cita", post.text) // Markdown tal cual, sin el escapado HTML de Reddit
        assertEquals("u/autora", post.authorHandle)
        assertEquals(1764761095000L, post.publishedAt)
        assertTrue(post.media.isEmpty())
        assertTrue(post.complete)
        assertNull(post.resolvedUrl) // URL larga: nada que resolver
    }

    @Test fun gallery_in_order_skipping_invalid() = runTest {
        serveFixture("gallery.json")
        val post = extractor.extract(postUrl)
        assertEquals(
            listOf(
                ExtractedMedia(MediaType.IMAGE, "https://preview.redd.it/img2.png?width=1920&format=png&auto=webp&s=2", 1920, 1080),
                ExtractedMedia(MediaType.IMAGE, "https://preview.redd.it/img1.jpg?width=800&format=pjpg&auto=webp&s=1", 800, 600),
            ),
            post.media,
        )
        assertFalse(post.complete) // un elemento sin procesar: falta un medio
    }

    @Test fun inline_images_follow_text_order() = runTest {
        serveFixture("inline.json")
        val post = extractor.extract(postUrl)
        assertEquals(
            listOf(
                ExtractedMedia(MediaType.IMAGE, "https://preview.redd.it/fotob.png?width=640&format=png&auto=webp&s=b", 640, 480),
                ExtractedMedia(MediaType.IMAGE, "https://preview.redd.it/fotoa.jpg?width=800&format=pjpg&auto=webp&s=a", 800, 600),
                ExtractedMedia(MediaType.GIF, "https://preview.redd.it/animg.gif?format=mp4&s=g", 320, 240),
            ),
            post.media,
        )
        // Cada imagen deja en el texto una marca con su número, en el sitio donde estaba.
        assertEquals("Primero el gato:\n\n📷 1\n\nLuego el perro:\n\n📷 2\n\nY bailando:\n\n📷 3", post.text)
        assertTrue(post.complete)
    }

    @Test fun animated_gallery_item_is_kept_as_gif() = runTest {
        serveFixture("gallery_animated.json")
        val post = extractor.extract(postUrl)
        assertEquals(
            listOf(
                ExtractedMedia(MediaType.GIF, "https://preview.redd.it/animg.gif?format=mp4&s=g", 320, 240),
                ExtractedMedia(MediaType.IMAGE, "https://preview.redd.it/img1.jpg?width=800&format=pjpg&auto=webp&s=1", 800, 600),
            ),
            post.media,
        )
        assertTrue(post.complete) // antes el GIF se saltaba y el post quedaba incompleto
    }

    @Test fun direct_image_post() = runTest {
        serveFixture("image.json")
        assertEquals(listOf(ExtractedMedia(MediaType.IMAGE, "https://i.redd.it/foto.jpg", 1000, 750)), extractor.extract(postUrl).media)
    }

    @Test fun video_carries_audio_candidates() = runTest {
        serveFixture("video.json")
        val post = extractor.extract(postUrl)
        val video = post.media.single()
        assertEquals("https://v.redd.it/vid1/CMAF_720.mp4?source=fallback", video.url)
        assertEquals("https://v.redd.it/vid1/CMAF_AUDIO_128.mp4", video.audioUrls.first())
        assertTrue(video.audioUrls.contains("https://v.redd.it/vid1/DASH_AUDIO_64.mp4"))
        assertTrue(post.complete)
    }

    @Test fun link_post_has_no_media() = runTest {
        serveFixture("link_post.json")
        val post = extractor.extract(postUrl)
        assertEquals("Artículo interesante", post.title)
        assertNull(post.text)
        assertTrue(post.media.isEmpty())
    }

    @Test fun blocked_403_falls_back_to_oembed() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("You've been blocked by network security."))
        serveFixture("oembed.json")
        val post = extractor.extract(postUrl)
        server.takeRequest()
        assertEquals("/oembed?url=https%3A%2F%2Fwww.reddit.com%2Fr%2Fprueba%2Fcomments%2Fabc%2F", server.takeRequest().path)
        assertEquals("Título del post", post.title)
        assertEquals("u/autora", post.authorHandle)
        assertNull(post.text)
        assertTrue(post.media.isEmpty())
        assertFalse(post.complete) // sin texto ni medios: queda PARTIAL para reintentar
        assertEquals("https://www.reddit.com/r/prueba/comments/abc/", post.resolvedUrl)
    }

    @Test fun blocked_403_and_oembed_failing_throws() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(404))
        assertFails { extractor.extract(postUrl) }
    }

    @Test fun blocked_403_on_redd_it_throws() = runTest {
        server.enqueue(MockResponse().setResponseCode(403)) // sin subreddit, oEmbed no acepta la URL
        assertFails { extractor.extract("https://redd.it/abc") }
    }

    @Test fun html_200_throws() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html><body>blocked</body></html>"))
        assertFails { extractor.extract(postUrl) }
    }

    @Test fun empty_listing_throws() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("[]"))
        assertFails { extractor.extract(postUrl) }
    }

    @Test fun oversized_response_throws() = runTest {
        // Más de Http.MAX_HTML_BYTES: se corta la lectura y el JSON queda roto.
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(" ".repeat(Http.MAX_HTML_BYTES) + javaClass.getResource("/fixtures/reddit/self_post.json")!!.readText()))
        assertFails { extractor.extract(postUrl) }
    }
}
