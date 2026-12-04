package com.d4vram.feedvault.extract

import com.d4vram.feedvault.model.Network
import java.time.ZonedDateTime
import java.time.ZoneId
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

class ThreadsExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: ThreadsExtractor

    @Before fun setUp() {
        server.start()
        extractor = ThreadsExtractor(Http.client(), server.url("/").toString().trimEnd('/'))
    }
    @After fun tearDown() = server.shutdown()

    private fun fixture(name: String) = javaClass.getResource("/fixtures/threads/$name")!!.readText()

    @Test fun can_handle_post_urls_only() {
        assertTrue(extractor.canHandle("https://www.threads.com/@zuck/post/DIE2cjxy0hO"))
        assertTrue(extractor.canHandle("https://www.threads.net/@zuck/post/DIE2cjxy0hO?xmt=abc"))
        assertFalse(extractor.canHandle("https://www.threads.com/@zuck"))
        assertFalse(extractor.canHandle("https://example.com/@zuck/post/DIE2cjxy0hO"))
    }

    @Test fun asks_embed_with_honest_user_agent() = runTest {
        server.enqueue(MockResponse().setBody(fixture("embed_link.html")))
        extractor.extract("https://www.threads.net/@zuck/post/DIE2cjxy0hO?xmt=abc")
        val request = server.takeRequest()
        assertEquals("/@zuck/post/DIE2cjxy0hO/embed", request.path)
        assertEquals(ThreadsExtractor.USER_AGENT, request.getHeader("User-Agent"))
    }

    @Test fun unwraps_links_and_reads_author_and_date() = runTest {
        server.enqueue(MockResponse().setBody(fixture("embed_link.html")))
        val post = extractor.extract("https://www.threads.com/@zuck/post/DIE2cjxy0hO")
        assertEquals(Network.THREADS, post.network)
        assertEquals("New drop: https://llama.com/4", post.text)
        assertEquals("@zuck", post.authorHandle)
        val expected = ZonedDateTime.of(2025, 4, 5, 11, 58, 0, 0, ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli()
        assertEquals(expected, post.publishedAt)
        assertFalse("sin medios: se completa con la captura", post.complete)
    }

    @Test fun reply_keeps_only_the_post_not_its_parent() = runTest {
        server.enqueue(MockResponse().setBody(fixture("embed_reply.html")))
        val post = extractor.extract("https://www.threads.com/@mosseri/post/C2xieeovAIA")
        assertEquals("@mosseri", post.authorHandle)
        assertTrue(post.text!!.startsWith("We understand, and it’s on the table."))
        assertFalse("Will lists get chronological feeds?" in post.text!!)
    }

    @Test fun login_wall_fails_so_generic_answers() = runTest {
        server.enqueue(MockResponse().setBody("<html><body><div id=\"root\"></div></body></html>"))
        try {
            extractor.extract("https://www.threads.com/@zuck/post/DIE2cjxy0hO")
            fail("se esperaba ExtractionException")
        } catch (_: ExtractionException) {}
    }

    @Test fun timestamp_without_zone_is_read_as_pacific() {
        assertNull(parseThreadsTimestamp("yesterday"))
        val expected = ZonedDateTime.of(2024, 1, 31, 10, 4, 0, 0, ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli()
        assertEquals(expected, parseThreadsTimestamp("10:04 AM · Jan 31, 2024"))
    }
}
