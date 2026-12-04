package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.time.Instant
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json es de Android: Robolectric pone la implementación real en la JVM. */
@RunWith(RobolectricTestRunner::class)
class MastodonExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: MastodonExtractor
    private val routes = mutableMapOf<String, MockResponse>()
    private val hosts = mutableListOf<String>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = routes[request.path] ?: MockResponse().setResponseCode(404)
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        extractor = MastodonExtractor(Http.client()) { host -> hosts += host; base }
    }
    @After fun tearDown() = server.shutdown()

    private fun route(path: String, fixture: String) {
        routes[path] = MockResponse().setHeader("Content-Type", "application/json")
            .setBody(javaClass.getResource("/fixtures/mastodon/$fixture")!!.readText())
    }

    @Test fun can_handle_status_paths_on_any_host() {
        assertTrue(extractor.canHandle("https://mastodon.social/@Mastodon/116929144390213579"))
        assertTrue(extractor.canHandle("https://fosstodon.org/@someone@example.social/116929144390213579"))
        assertTrue(extractor.canHandle("https://mastodon.social/users/Mastodon/statuses/116929144390213579"))
        assertFalse(extractor.canHandle("https://mastodon.social/@Mastodon"))
        assertFalse(extractor.canHandle("https://example.com/blog/post-1"))
        assertFalse("YouTube usa /@canal", extractor.canHandle("https://www.youtube.com/@android/123"))
    }

    @Test fun status_with_image_and_author_thread() = runTest {
        route("/api/v1/statuses/116929144390213579", "status_image.json")
        route("/api/v1/statuses/116929144390213579/context", "context.json")
        val post = extractor.extract("https://mastodon.social/@Mastodon/116929144390213579")
        assertEquals(listOf("mastodon.social"), hosts.distinct())
        assertEquals(Network.MASTODON, post.network)
        assertEquals("Mastodon", post.authorName)
        assertEquals("@Mastodon@mastodon.social", post.authorHandle)
        assertEquals(Instant.parse("2026-07-16T10:19:09.512Z").toEpochMilli(), post.publishedAt)
        val text = post.text!!
        assertTrue(text.startsWith("New in Mastodon 4.6: Newsletters 📬\n\nMastodon servers now support"))
        assertTrue("enlace entero", "https://blog.joinmastodon.org/2026/06/mastodon-4.6/" in text)
        assertTrue("apóstrofo decodificado", "We're building" in text)
        assertTrue("respuesta del autor", "subscribe to Mastodon feeds via RSS" in text)
        assertTrue("@FediTips" in text)
        assertFalse("respuesta de otra cuenta", "Nice!" in text)
        assertFalse("respuesta del autor a otra cuenta, fuera del hilo", "Thanks!" in text)
        val image = post.media.single()
        assertEquals(MediaType.IMAGE, image.type)
        assertTrue(image.url.endsWith("/original/4541caf1a6f64af8.png"))
        assertEquals(734, image.width)
        assertTrue(post.complete)
    }

    @Test fun gifv_is_saved_as_gif_and_missing_context_is_fine() = runTest {
        route("/api/v1/statuses/116839714185151652", "status_gifv.json") // sin contexto: 404
        val post = extractor.extract("https://mastodon.social/@Mastodon/116839714185151652")
        assertEquals(MediaType.GIF, post.media.single().type)
        assertTrue(post.media.single().url.endsWith(".mp4"))
        assertTrue(post.complete)
    }

    @Test fun account_without_display_name_shows_its_username() = runTest {
        val body = javaClass.getResource("/fixtures/mastodon/status_gifv.json")!!.readText()
            .replace(Regex(""""display_name": *"Mastodon""""), "\"display_name\": \"\"")
        routes["/api/v1/statuses/116839714185151652"] = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        val post = extractor.extract("https://mastodon.social/@Mastodon/116839714185151652")
        assertEquals("Mastodon", post.authorName)
    }

    @Test fun quote_is_appended_and_re_line_dropped() = runTest {
        route("/api/v1/statuses/116880064749565066", "status_quote.json")
        val text = extractor.extract("https://mastodon.social/@Mastodon/116880064749565066").text!!
        assertTrue(text.startsWith("Congratulations to @someone! #Fediverse"))
        assertFalse("RE:" in text)
        assertTrue("> We shipped it!\n> — @someone@example.social" in text)
    }

    @Test fun closed_api_fails_so_generic_answers() = runTest {
        routes["/api/v1/statuses/1"] = MockResponse().setResponseCode(401)
        try {
            extractor.extract("https://closed.example/@a/1")
            fail("se esperaba ExtractionException")
        } catch (_: ExtractionException) {}
    }

    @Test fun html_to_text_keeps_line_breaks() {
        assertEquals("one\ntwo\n\nthree", htmlToText("<p>one<br>two</p><p>three</p>"))
        assertEquals("plain", htmlToText("plain"))
    }
}
