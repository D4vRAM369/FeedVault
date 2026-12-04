package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
class PinterestExtractorTest {
    private val server = MockWebServer()
    private lateinit var extractor: PinterestExtractor
    private lateinit var base: String
    private var fixture = "pin_image.json"
    /** Rutas de imagen que responden 200 al HEAD; el resto, 403 (como Pinterest con muchas originals). */
    private val existing = mutableSetOf<String>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                return when {
                    path == "/v3/pidgets/pins/info/" -> MockResponse().setHeader("Content-Type", "application/json").setBody(
                        javaClass.getResource("/fixtures/pinterest/$fixture")!!.readText()
                            .replace("IMG_BASE", "$base/img").replace("VID_BASE", "$base/vid"),
                    )
                    path in existing -> MockResponse()
                    else -> MockResponse().setResponseCode(403)
                }
            }
        }
        server.start()
        base = server.url("/").toString().trimEnd('/')
        extractor = PinterestExtractor(Http.client(), apiBase = base)
    }
    @After fun tearDown() = server.shutdown()

    @Test fun can_handle_pins_and_short_links_only() {
        assertTrue(extractor.canHandle("https://es.pinterest.com/pin/424605071146468181/sent/?invite_code=x"))
        assertTrue(extractor.canHandle("https://www.pinterest.com/pin/some-title--424605071146468181/"))
        assertTrue(extractor.canHandle("https://pin.it/3abcDEF"))
        assertFalse(extractor.canHandle("https://www.pinterest.com/pinterest/"))
        assertFalse(extractor.canHandle("https://example.com/pin/424605071146468181"))
    }

    @Test fun image_pin_prefers_original_and_unescapes_description() = runTest {
        existing += "/img/originals/71/7e/82/717e82603706ad0330236d0cd4dd52ca.jpg"
        val post = extractor.extract("https://pinterest.com/pin/424605071146468181")
        assertEquals(Network.PINTEREST, post.network)
        assertEquals("Pinterest", post.authorName)
        assertEquals("@pinterest", post.authorHandle)
        assertTrue(post.text!!.startsWith("Handcrafted leather pouch – full-grain leather."))
        assertTrue(post.text!!.endsWith("\n\nhttps://giftenmarket.com/products/mens-leather-pouch?variant=45143088988390"))
        assertEquals(listOf("$base/img/originals/71/7e/82/717e82603706ad0330236d0cd4dd52ca.jpg"), post.media.map { it.url })
        assertEquals("pin id goes to the API", "424605071146468181", server.takeRequest().requestUrl!!.queryParameter("pin_ids"))
    }

    @Test fun image_pin_falls_back_to_736x_when_original_is_forbidden() = runTest {
        existing += "/img/736x/71/7e/82/717e82603706ad0330236d0cd4dd52ca.jpg"
        val post = extractor.extract("https://pinterest.com/pin/424605071146468181")
        assertEquals(listOf("$base/img/736x/71/7e/82/717e82603706ad0330236d0cd4dd52ca.jpg"), post.media.map { it.url })
    }

    @Test fun story_pin_keeps_every_page_and_takes_mp4_over_hls() = runTest {
        fixture = "pin_story.json"
        val post = extractor.extract("https://pinterest.com/pin/487022147228103043")
        assertEquals("Autumn walks", post.title)
        assertNull(post.text)
        assertEquals("@PinterestUK", post.authorHandle)
        assertEquals(listOf(MediaType.IMAGE, MediaType.VIDEO), post.media.map { it.type })
        assertEquals("$base/img/originals/16/6a/e3/166ae33c178dd90364d5d17153191cf4.jpg", post.media[0].url)
        assertEquals(4284, post.media[0].width)
        assertEquals("$base/vid/exp7/page2.mp4", post.media[1].url)
    }

    @Test fun video_pin_takes_widest_mp4() = runTest {
        fixture = "pin_video.json"
        val post = extractor.extract("https://pinterest.com/pin/1000000000000000001")
        assertEquals("Synthetic video pin", post.title)
        assertEquals(listOf("$base/vid/720p/video.mp4"), post.media.map { it.url })
        assertEquals(MediaType.VIDEO, post.media.single().type)
    }

    @Test fun empty_data_is_a_definitive_failure() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("""{"status":"success","data":[]}""")
        }
        try {
            extractor.extract("https://pinterest.com/pin/1")
            fail("expected ExtractionException")
        } catch (e: ExtractionException) {
            assertEquals("Pin unavailable", e.message)
        }
    }
}
