package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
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

class GenericExtractorTest {
    private val server = MockWebServer()
    private val extractor = GenericExtractor(Http.client())

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    private fun fixture(name: String) = javaClass.getResource("/fixtures/generic/$name")!!.readText()
    private fun serve(body: String, type: String = "text/html; charset=utf-8", code: Int = 200) =
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", type).setBody(body))
    private fun url() = server.url("/p").toString()

    private suspend fun assertExtractionFails(messagePart: String) {
        try {
            extractor.extract(url())
            fail("se esperaba ExtractionException")
        } catch (e: ExtractionException) {
            assertTrue(e.message, e.message!!.contains(messagePart))
        }
    }

    @Test fun error_page_text_is_dropped_and_post_is_partial() = runTest {
        serve("""<html><head><meta property="og:title" content="Who are the founders of Quora? - Quora"></head>
            <body><p>Something went wrong. Wait a moment and try again.</p></body></html>""")
        val post = extractor.extract(url())
        assertEquals("Who are the founders of Quora? - Quora", post.title)
        assertNull(post.text)
        assertFalse(post.complete)
    }

    @Test fun hidden_error_text_is_never_the_post_text() = runTest {
        serve("""<html><head><title>Mi gato Robin - Quora</title></head><body>
            <div id="staticError" style="display: none;"><p>Algo ha fallado. Espera un momento y vuelve a intentarlo.</p></div></body></html>""")
        val post = extractor.extract(url())
        assertNull(post.text)
        assertFalse(post.complete)
    }

    @Test fun cloudflare_challenge_is_an_empty_partial_post_not_an_error() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setHeader("Server", "cloudflare").setHeader("cf-mitigated", "challenge")
            .setHeader("Content-Type", "text/html").setBody("<html><head><title>Just a moment...</title></head><body><p>Enable JavaScript and cookies to continue</p></body></html>"))
        val post = extractor.extract(url())
        assertNull(post.title)
        assertNull(post.text)
        assertTrue(post.media.isEmpty())
        assertFalse(post.complete)
    }

    @Test fun challenge_title_served_with_200_is_not_kept() = runTest {
        serve("<html><head><title>Just a moment...</title></head><body><p>Verifying you are human. This may take a few seconds.</p></body></html>")
        val post = extractor.extract(url())
        assertNull(post.title)
        assertNull(post.text)
    }

    @Test fun reports_url_after_redirects() = runTest {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/final"))
        serve(fixture("no_og.html"))
        assertEquals(server.url("/final").toString(), extractor.extract(url()).resolvedUrl)
    }

    @Test fun article_fixture_extracts_title_text_author_two_images_and_date() = runTest {
        serve(fixture("article.html"))
        val post = extractor.extract(url())
        assertEquals("Cómo hacer pan de masa madre", post.title)
        assertEquals("Primer párrafo del artículo.\n\nSegundo párrafo del artículo.", post.text)
        assertEquals("Ana Panadera", post.authorName)
        assertEquals(Instant.parse("2025-03-01T10:00:00Z").toEpochMilli(), post.publishedAt)
        assertEquals(listOf("https://cdn.example.com/a.jpg", server.url("/img/b.jpg").toString()), post.media.map { it.url })
        assertTrue(post.media.all { it.type == MediaType.IMAGE })
    }

    @Test fun no_og_falls_back_to_title_tag_and_paragraph_text() = runTest {
        serve(fixture("no_og.html"))
        val post = extractor.extract(url())
        assertEquals("Página sin OpenGraph", post.title)
        assertEquals("Solo un párrafo.", post.text)
        assertTrue(post.media.isEmpty())
    }

    @Test fun non_http_og_images_are_dropped() = runTest {
        serve("""<html><head><meta property="og:image" content="data:image/png;base64,AAAA"><meta property="og:image" content="https://cdn.example.com/ok.jpg"></head></html>""")
        assertEquals(listOf("https://cdn.example.com/ok.jpg"), extractor.extract(url()).media.map { it.url })
    }

    @Test fun direct_image_url_returns_single_image_media() = runTest {
        serve("jpegbytes", type = "image/jpeg")
        val post = extractor.extract(url())
        assertEquals(listOf(ExtractedMedia(MediaType.IMAGE, url())), post.media)
        assertNull(post.text)
    }

    @Test fun direct_video_url_returns_single_video_media() = runTest {
        serve("mp4bytes", type = "video/mp4")
        assertEquals(listOf(ExtractedMedia(MediaType.VIDEO, url())), extractor.extract(url()).media)
    }

    @Test fun pdf_throws_extraction_exception_with_unsupported_content_type() = runTest {
        serve("%PDF", type = "application/pdf")
        assertExtractionFails("application/pdf")
    }

    @Test fun html_body_over_2_mib_is_truncated_not_oom() = runTest {
        serve("<html><head><meta property=\"og:title\" content=\"Grande\"></head><body>" + "a".repeat(5 * 1024 * 1024))
        assertEquals("Grande", extractor.extract(url()).title)
    }

    @Test fun http_404_throws_extraction_exception() = runTest {
        serve("no", code = 404)
        assertExtractionFails("404")
    }
}
