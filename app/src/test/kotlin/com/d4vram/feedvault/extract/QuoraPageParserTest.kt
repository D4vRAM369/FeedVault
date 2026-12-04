package com.d4vram.feedvault.extract

import com.d4vram.feedvault.model.Network
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json es de Android: Robolectric pone la implementación real en la JVM. HTML sintético (Quora no se deja leer sin navegador). */
@RunWith(RobolectricTestRunner::class)
class QuoraPageParserTest {
    private fun page(name: String) = javaClass.getResource("/fixtures/quora/$name")!!.readText()
    private val q = "https://quora.com/How-do-bees-make-honey"

    @Test fun answer_link_picks_that_answer_with_text_author_date_and_images() {
        val post = QuoraPageParser.parse(page("answer.html"), "$q/answer/Ana-Example")
        assertEquals(Network.QUORA, post.network)
        assertEquals("How do bees make honey?", post.title)
        assertEquals("They collect nectar.\n\nThen they evaporate it.", post.text)
        assertEquals("Ana Example", post.authorName)
        assertEquals(Instant.parse("2022-03-04T05:06:07Z").toEpochMilli(), post.publishedAt)
        assertEquals(listOf("https://qph.cf2.quoracdn.net/main-qimg-1111bbbb"), post.media.map { it.url })
        assertTrue(post.complete)
    }

    @Test fun question_link_keeps_the_question() {
        val post = QuoraPageParser.parse(page("answer.html"), q)
        assertEquals("How do bees make honey?", post.title)
        assertEquals("Asker", post.authorName)
        assertTrue(post.media.isEmpty())
        assertTrue(post.complete)
    }

    @Test fun answer_not_on_the_page_is_partial_with_the_question() {
        val post = QuoraPageParser.parse(page("answer.html"), "$q/answer/Nobody")
        assertEquals("How do bees make honey?", post.title)
        assertEquals("Asker", post.authorName)
        assertFalse(post.complete)
    }

    @Test fun challenge_page_is_not_saved() {
        try {
            QuoraPageParser.parse(page("challenge.html"), q)
            fail("expected ExtractionException")
        } catch (e: ExtractionException) {
            assertEquals("No Quora question on the page", e.message)
        }
    }
}
