package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import java.time.Instant
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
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
class BlueskyExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: BlueskyExtractor
    private lateinit var base: String
    /** Ruta (sin query) → respuesta. Lo que no esté, 404. */
    private val routes = mutableMapOf<String, MockResponse>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                routes[request.requestUrl!!.encodedPath] ?: MockResponse().setResponseCode(404)
        }
        server.start()
        base = server.url("/").toString().trimEnd('/')
        extractor = BlueskyExtractor(Http.client(), apiBase = base, plcBase = "$base/plc")
        route("/plc/did:plc:z72i7hdynmk6r22z27h6tvur", "did_doc.json")
    }
    @After fun tearDown() = server.shutdown()

    private fun route(path: String, fixture: String) {
        val body = javaClass.getResource("/fixtures/bluesky/$fixture")!!.readText().replace("PDS_BASE", "$base/pds")
        routes[path] = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }
    private fun v2(fixture: String) = route("/xrpc/app.bsky.unspecced.getPostThreadV2", fixture)
    private fun v1(fixture: String) = route("/xrpc/app.bsky.feed.getPostThread", fixture)

    @Test fun can_handle_post_urls_only() {
        assertTrue(extractor.canHandle("https://bsky.app/profile/bsky.app/post/3n2opitxdyc2j"))
        assertTrue(extractor.canHandle("https://bsky.app/profile/did:plc:z72i7hdynmk6r22z27h6tvur/post/3n2opitxdyc2j"))
        assertFalse(extractor.canHandle("https://bsky.app/profile/bsky.app"))
        assertFalse(extractor.canHandle("https://example.com/profile/a/post/b"))
    }

    @Test fun author_thread_joins_op_posts_skips_others_and_expands_links() = runTest {
        v2("thread_video.json")
        val post = extractor.extract("https://bsky.app/profile/bsky.app/post/3n2opitxdyc2j")
        assertEquals(Network.BLUESKY, post.network)
        assertEquals("Bluesky", post.authorName)
        assertEquals("@bsky.app", post.authorHandle)
        assertEquals(Instant.parse("2026-11-19T18:33:36.813Z").toEpochMilli(), post.publishedAt)
        val text = post.text!!
        assertTrue(text.startsWith("v1.138 is live!"))
        assertTrue("enlace completo", "https://bsky.app/settings/beta-features" in text)
        assertFalse("enlace recortado", "bet..." in text)
        assertTrue("respuesta del autor", "We’ve also made it easier to share posts" in text)
        assertTrue("tercera parte del hilo", "View counts—now available in beta—appear" in text)
        assertFalse("respuesta de otra cuenta", "Nice update!" in text)
        assertTrue(post.complete)
    }

    @Test fun video_comes_as_mp4_blob_from_authors_pds() = runTest {
        v2("thread_video.json")
        val post = extractor.extract("https://bsky.app/profile/bsky.app/post/3n2opitxdyc2j")
        val videos = post.media.filter { it.type == MediaType.VIDEO }
        assertEquals(2, videos.size)
        assertEquals(
            "$base/pds/xrpc/com.atproto.sync.getBlob?did=did%3Aplc%3Az72i7hdynmk6r22z27h6tvur&cid=bafkreiavlqznqay24hdpwzzr7tjsy65gbjggiwug2djr6nfw7lszaztrk4",
            videos.first().url,
        )
        assertEquals(1080, videos.first().width)
        assertEquals(1728, videos.first().height)
    }

    @Test fun unknown_pds_keeps_text_but_marks_partial() = runTest {
        v2("thread_video.json")
        routes.remove("/plc/did:plc:z72i7hdynmk6r22z27h6tvur")
        val post = extractor.extract("https://bsky.app/profile/bsky.app/post/3n2opitxdyc2j")
        assertTrue(post.media.isEmpty())
        assertTrue(post.text!!.startsWith("v1.138 is live!"))
        assertFalse(post.complete)
    }

    @Test fun quote_post_keeps_quoted_text() = runTest {
        v2("quote.json")
        val text = extractor.extract("https://bsky.app/profile/bsky.app/post/3n3fbpqxoj227").text!!
        assertTrue(text.startsWith("That's just science 👇"))
        assertTrue("> Cats sleep 15 hours a day.\n> — @quoted.example.com" in text)
    }

    @Test fun link_card_keeps_link_title_description_and_thumbnail() = runTest {
        v2("external.json")
        val post = extractor.extract("https://bsky.app/profile/bsky.app/post/3n4nsllwo622v")
        // Bluesky suele quitar la URL del texto cuando hay tarjeta: el enlace solo vive en el embed.
        assertEquals(
            "This week we're obsessed with this little friend.\n\n[Atmochi](https://atmochi.pet)\n" +
                "A tiny pet that grows by eating your records from other Atmosphere apps.",
            post.text,
        )
        assertEquals(1, post.media.size)
        assertEquals(MediaType.IMAGE, post.media[0].type)
        assertTrue(post.media[0].url.startsWith("https://cdn.bsky.app/img/feed_thumbnail/"))
        assertTrue(post.complete)
    }

    @Test fun falls_back_to_stable_endpoint_when_v2_fails() = runTest {
        v1("v1_images.json") // V2 sin ruta: 404
        val post = extractor.extract("https://bsky.app/profile/bsky.app/post/3n2m24be4e223")
        assertTrue(post.text!!.startsWith("Encrypted DMs from your Bluesky profile"))
        val image = post.media.single()
        assertEquals(MediaType.IMAGE, image.type)
        assertTrue(image.url.startsWith("https://cdn.bsky.app/img/feed_fullsize/plain/"))
        assertEquals(2400, image.width)
    }

    @Test fun deleted_post_fails_so_generic_answers() = runTest {
        routes["/xrpc/app.bsky.feed.getPostThread"] = MockResponse()
            .setBody("""{"thread":{"${'$'}type":"app.bsky.feed.defs#notFoundPost","uri":"at://x/app.bsky.feed.post/y","notFound":true}}""")
        try {
            extractor.extract("https://bsky.app/profile/bsky.app/post/3n2m24be4e223")
            fail("se esperaba ExtractionException")
        } catch (_: ExtractionException) {}
    }

    @Test fun expand_links_uses_utf8_byte_offsets() {
        // «ñ» ocupa 2 bytes: con índices de caracteres el enlace quedaría desplazado.
        val text = "ñ ver a.com/x..."
        val facets = JSONArray("""[{"index":{"byteStart":7,"byteEnd":17},"features":[{"${'$'}type":"app.bsky.richtext.facet#link","uri":"https://a.com/xyz"}]}]""")
        assertEquals("ñ ver https://a.com/xyz", expandLinks(text, facets))
    }
}
