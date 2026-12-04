package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json es de Android: Robolectric pone la implementación real en la JVM. */
@RunWith(RobolectricTestRunner::class)
class ThreadsPageParserTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/threads/$name")!!.readText()

    @Test fun video_post_with_author_thread() {
        val post = ThreadsPageParser.parse(fixture("page_video.html"), "DgIeirwgEn-")
        assertEquals(Network.THREADS, post.network)
        assertEquals("Adam Mosseri", post.authorName)
        assertEquals("@mosseri", post.authorHandle)
        assertEquals(1795540809000L, post.publishedAt)
        val text = post.text!!
        assertTrue(text.startsWith("No, Instagram doesn’t listen through your microphone"))
        assertTrue("hilo del autor", "(Synthetic) Part two of the thread.\n\n(Synthetic) Part three." in text)
        assertFalse("respuestas de otras cuentas", "Great video!" in text || "Agreed." in text)
        val video = post.media.single()
        assertEquals(MediaType.VIDEO, video.type)
        assertTrue(video.url.contains(".mp4"))
        assertEquals(720, video.width)
        assertTrue(post.complete)
    }

    @Test fun image_post_takes_largest_candidate() {
        val post = ThreadsPageParser.parse(fixture("page_image.html"), "DggKLJIJTM7")
        assertEquals("You still sure about this @someone?", post.text)
        val image = post.media.single()
        assertEquals(MediaType.IMAGE, image.type)
        assertEquals(2560, image.width)
        assertFalse("s1080x1080" in image.url)
    }

    @Test fun carousel_and_full_links() {
        val html = """<script type="application/json">{"data":{"media":{"code":"C1","taken_at":1,"media_type":8,"user":{"username":"a"},
            "text_post_app_info":{"text_fragments":{"fragments":[{"plaintext":"See "},{"plaintext":"llama.com/4","link_fragment":{"uri":"http://llama.com/4"}}]}},
            "carousel_media":[{"image_versions2":{"candidates":[{"url":"https://cdn.example/1.jpg","width":10,"height":10}]}},
                              {"video_versions":[{"url":"https://cdn.example/2.mp4"}]}]}}}</script>"""
        val post = ThreadsPageParser.parse(html, "C1")
        assertEquals("See http://llama.com/4", post.text)
        assertEquals(listOf(MediaType.IMAGE, MediaType.VIDEO), post.media.map { it.type })
    }

    @Test fun page_without_the_post_fails() {
        try {
            ThreadsPageParser.parse("<html><body>Log in to Threads</body></html>", "C1")
            fail("se esperaba ExtractionException")
        } catch (_: ExtractionException) {}
    }
}
