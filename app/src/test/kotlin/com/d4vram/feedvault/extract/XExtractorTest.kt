package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.time.Instant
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
class XExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: XExtractor

    @Before fun setUp() {
        server.start()
        extractor = XExtractor(Http.client(), server.url("/").toString().trimEnd('/'))
    }
    @After fun tearDown() = server.shutdown()

    private fun serveFixture(name: String, code: Int = 200) = server.enqueue(
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json")
            .setBody(javaClass.getResource("/fixtures/x/$name")!!.readText()),
    )
    private suspend fun extract(id: String = "2128450402186387868") = extractor.extract("https://x.com/anaprueba/status/$id")

    private suspend fun assertFails(block: suspend () -> Unit) {
        try { block(); fail("se esperaba ExtractionException") } catch (_: ExtractionException) {}
    }

    @Test fun article_keeps_title_summary_and_cover_as_partial() = runTest {
        serveFixture("article.json")
        val post = extract()
        assertEquals("Mi artículo nuevo https://x.com/i/article/1\n\n## Título\n\nResumen", post.text)
        assertEquals(MediaType.IMAGE to "https://pbs.twimg.com/media/COVER.jpg", post.media.last().let { it.type to it.url })
        assertFalse(post.complete) // la captura completa el cuerpo
    }

    @Test fun article_without_cover_or_summary_keeps_title() = runTest {
        val json = org.json.JSONObject(javaClass.getResource("/fixtures/x/article.json")!!.readText())
        json.getJSONObject("article").apply { remove("cover_media"); remove("preview_text") }
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(json.toString()))
        val post = extract()
        assertTrue(post.text!!.endsWith("\n\n## Título"))
        assertTrue(post.media.isEmpty())
    }

    @Test fun token_matches_react_tweet_algorithm() {
        // Valores de node: ((Number(id) / 1e15) * Math.PI).toString(36).replace(/(0+|\.)/g, "")
        assertEquals("6dq1a2xwd93", syndicationToken("20"))
        assertEquals("138spvehogpo", syndicationToken("123"))
        assertEquals("3unkjt2ir2f", syndicationToken("1588866345678901234"))
        assertEquals("55qq2hsyb5m", syndicationToken("2128450402186387868"))
    }

    @Test fun can_handle_status_urls_only() {
        assertTrue(extractor.canHandle("https://x.com/a/status/123"))
        assertTrue(extractor.canHandle("https://mobile.twitter.com/a/status/123?s=20")) // el worker pasa la URL original
        assertFalse(extractor.canHandle("https://x.com/a"))
        assertFalse(extractor.canHandle("https://example.com/status/1"))
    }

    @Test fun request_uses_id_and_token() = runTest {
        serveFixture("text_only.json")
        extractor.extract("https://x.com/a/status/123?s=20")
        assertEquals("/tweet-result?id=123&token=138spvehogpo&lang=es", server.takeRequest().path)
    }

    @Test fun photo_and_video_tweet() = runTest {
        serveFixture("photo_video.json")
        val post = extract()
        assertEquals(Network.X, post.network)
        assertEquals("Ana Prueba", post.authorName)
        assertEquals("@anaprueba", post.authorHandle)
        assertEquals(Instant.parse("2026-12-03T11:24:55Z").toEpochMilli(), post.publishedAt)
        // &amp; decodificado, t.co del enlace expandido, t.co final de los medios fuera.
        assertEquals("Pan & café 🍞 receta: https://example.com/receta", post.text)
        assertEquals(
            listOf(
                ExtractedMedia(MediaType.IMAGE, "https://pbs.twimg.com/media/FotoA.jpg?name=orig", 1200, 800),
                ExtractedMedia(MediaType.VIDEO, "https://video.twimg.com/amplify_video/1/vid/1280x720/high.mp4", 1280, 720),
            ),
            post.media,
        )
        assertTrue(post.complete)
    }

    @Test fun hls_only_video_is_skipped_and_marks_incomplete() = runTest {
        serveFixture("hls_only.json") // foto + animated_gif que solo trae .m3u8
        val post = extract("40")
        assertEquals(listOf(MediaType.IMAGE), post.media.map { it.type })
        assertFalse(post.complete) // falta un medio: no es copia entera
    }

    private fun serveJson(json: String) = server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(json))
    private val user = "\"user\":{\"name\":\"Ana\",\"screen_name\":\"ana\"}"

    @Test fun url_entity_without_tco_is_ignored() = runTest {
        serveJson("""{"__typename":"Tweet","id_str":"1","text":"Hola","created_at":"2026-12-03T11:24:55.000Z",$user,
            "entities":{"urls":[{"expanded_url":"https://example.com"},{"url":"https://t.co/x","expanded_url":null}]}}""")
        assertEquals("Hola", extract("1").text)
    }

    @Test fun article_tweet_is_incomplete() = runTest {
        // Artículo de X (texto largo aparte): el embed solo trae el enlace.
        serveJson("""{"__typename":"Tweet","id_str":"1","text":"https://t.co/art","display_text_range":[0,16],"created_at":"2026-12-03T11:24:55.000Z",$user,
            "entities":{"urls":[{"url":"https://t.co/art","expanded_url":"http://x.com/i/article/2122340667510960129"}]}}""")
        assertFalse(extract("1").complete)
    }

    @Test fun long_note_tweet_is_incomplete() = runTest {
        serveFixture("long_note.json")
        assertFalse(extract("20").complete)
    }

    @Test fun text_only_tweet_has_no_media() = runTest {
        serveFixture("text_only.json")
        val post = extract("30")
        assertEquals("Solo texto, sin nada más.", post.text)
        assertTrue(post.media.isEmpty())
        assertNull(post.title)
        assertTrue(post.complete)
    }

    @Test fun tombstone_throws() = runTest {
        serveFixture("tombstone.json")
        assertFails { extract() }
    }

    @Test fun empty_json_throws() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{}"))
        assertFails { extract() }
    }

    @Test fun not_found_throws() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertFails { extract() }
    }
}
