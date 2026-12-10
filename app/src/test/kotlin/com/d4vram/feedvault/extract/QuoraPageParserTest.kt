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
        assertEquals("They collect nectar.\n\nThen they **evaporate** it.", post.text) // la negrita se conserva (D-041)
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

    @Test fun publication_without_structured_data_keeps_the_preview_as_partial() {
        val post = QuoraPageParser.parse(page("post_og.html"), "https://es.quora.com/profile/Autora/Mi-gato-Robin")
        assertEquals("Mi gato Robin", post.title)
        assertEquals("Esta es una publicación de prueba con un texto recortado...", post.text)
        assertEquals(listOf("https://qph.cf2.quoracdn.net/main-qimg-2222cccc"), post.media.map { it.url })
        assertFalse(post.complete)
    }

    @Test fun publication_with_article_data_is_complete() {
        val post = QuoraPageParser.parse(page("post_article.html"), "https://es.quora.com/profile/Autora/Mi-gato-Robin")
        assertEquals("Mi gato Robin", post.title)
        assertEquals("Primer párrafo.\n\nSegundo párrafo.", post.text)
        assertEquals("Autora Ejemplo", post.authorName)
        assertEquals(Instant.parse("2023-05-06T07:08:09Z").toEpochMilli(), post.publishedAt)
        assertTrue(post.complete)
    }

    @Test fun publication_reads_the_expanded_page_ignoring_the_cookie_banner_with_full_size_images() {
        val post = QuoraPageParser.parse(page("post_dom.html"), "https://es.quora.com/profile/Autora/Mi-gato-Robin")
        assertEquals("Mi gato Robin", post.title)
        assertEquals("Este es mi gato. Primer párrafo completo de la publicación.\n\nSegundo párrafo, que solo aparece al desplegar.", post.text)
        assertEquals(
            listOf("https://qph.cf2.quoracdn.net/main-qimg-3333dddd", "https://qph.cf2.quoracdn.net/main-qimg-4444eeee"),
            post.media.map { it.url },
        )
        assertTrue(post.complete)
    }

    @Test fun image_only_publication_keeps_its_image_and_never_a_comment_as_text() {
        val post = QuoraPageParser.parse(page("post_image_only.html"), "https://espacio.quora.com/ti-1")
        assertNull(post.text)
        assertEquals(listOf("https://qph.cf2.quoracdn.net/main-qimg-5555ffff"), post.media.map { it.url })
        assertTrue(post.complete)
    }

    @Test fun publication_without_any_meta_reads_the_page_and_never_the_hidden_error() {
        val post = QuoraPageParser.parse(page("post_no_meta.html"), "https://es.quora.com/profile/Autora/Mi-gato-Robin")
        assertEquals("Mi gato Robin", post.title)
        assertEquals("Este es mi gato. Primer párrafo completo de la publicación.\n\nSegundo párrafo de la publicación compartida.", post.text)
        assertEquals(listOf("https://qph.cf2.quoracdn.net/main-qimg-6666aaaa"), post.media.map { it.url })
        assertTrue(post.complete)
    }
}
