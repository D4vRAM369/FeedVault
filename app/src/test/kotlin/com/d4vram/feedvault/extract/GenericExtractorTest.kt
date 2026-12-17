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

    @Test fun vercel_checkpoint_429_is_an_empty_partial_post_not_a_temporary_error() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Server", "Vercel").setHeader("x-vercel-mitigated", "challenge")
            .setHeader("Content-Type", "text/html").setBody("<html><head><title>Vercel Security Checkpoint</title></head><body></body></html>"))
        val post = extractor.extract(url())
        assertNull(post.title)
        assertNull(post.text)
        assertFalse(post.complete)
        assertTrue(post.antibot)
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

    @Test fun blog_post_keeps_main_content_as_markdown_without_menus_cookies_sidebar_comments_or_edit_buttons() = runTest {
        serve(fixture("blog_post.html"))
        val post = extractor.extract(url())
        assertEquals(
            "Montar un huerto en el balcón es más fácil de lo que parece, incluso con **poca luz**.\n\n" +
                "## Qué plantar\n\n" +
                "Las aromáticas y las hojas verdes son las que mejor aguantan la sombra parcial del balcón.\n\n" +
                "- Albahaca\n- Lechuga\n\n" +
                "> Riega poco y a menudo, mejor por la mañana temprano.\n\n" +
                "```\nriego = 2 * semana\n```\n\n" +
                "Con estas tres reglas el primer año sale bien casi siempre, y el segundo ya sabrás qué ajustar.",
            post.text,
        )
        // og:image primero, luego las del cuerpo; el píxel de seguimiento (1×1) fuera.
        assertEquals(listOf("https://cdn.example.com/portada.jpg", server.url("/img/albahaca.jpg").toString()), post.media.map { it.url })
    }

    @Test fun page_listing_many_articles_keeps_them_all() = runTest {
        val items = (1..4).joinToString("") { "<article><h3>Postura $it</h3><p>Justificación número $it. ${"Cada postura lleva su justificación y su fuente, con texto de sobra. ".repeat(4)}</p></article>" }
        serve("""<html><body><div class="intro"><p>Cuatro preguntas sobre el partido y sus posiciones tema a tema.</p></div><div class="list">$items</div></body></html>""")
        val text = extractor.extract(url()).text!!
        (1..4).forEach { assertTrue(text, text.contains("Justificación número $it")) }
    }

    @Test fun wrapper_with_a_junk_name_around_the_whole_post_is_kept() = runTest {
        // Como Blogger: todo el post va dentro de <div class="widget Blog">, y «widget» es nombre de barra lateral.
        val para = "<p>" + "El texto del post de Blogger, con frases de verdad y sin menús. ".repeat(5) + "</p>"
        serve("""<html><body><div class="widget Blog"><div class="adb-detail__content"><div>$para$para</div></div></div>
            <div class="widget Label"><a href=/l1>Kotlin</a> <a href=/l2>Docs</a></div></body></html>""")
        val text = extractor.extract(url()).text!!
        assertTrue(text, text.contains("El texto del post de Blogger"))
        assertFalse(text, text.contains("Kotlin")) // el widget pequeño sí es basura
    }

    @Test fun news_article_drops_author_box_and_related_boxes_between_paragraphs() = runTest {
        // Como un artículo de Xataka: caja de autor arriba (foto, cargo, redes) y cajas «En Xataka → otro artículo» entre párrafos.
        val para = { n: Int -> "<p>Párrafo $n de la noticia, con frases completas y algún <a href=/x>enlace</a> dentro del texto.</p>" }
        serve("""<html><body><article>
            <div class="p-a-cr js-authors-container"><img src=/avatar/150_150.jpg class="author-avatar"><p>Ana Autora</p><small>Editora</small>
              <a href=https://social.example/ana>Linkedin</a> <a href=/autor/ana>2405 publicaciones de Ana Autora</a></div>
            ${para(1)}${para(2)}
            <div class="desvio"><a href=/otro><img src=/otro/375_142.jpg width=375 height=142></a><a href=/otro>En Xataka</a>
              <a href=/otro>Otro artículo relacionado que no es esta noticia</a></div>
            ${para(3)}<figure><img src=/foto-de-la-noticia.jpg width=800 height=500><figcaption>Pie de la foto</figcaption></figure>${para(4)}
            <figure><a href=/grande.jpg><img src=/esquema.jpg width=600 height=900></a><figcaption><a href=https://unsplash.example/x>Imagen | Unsplash</a></figcaption></figure>
            </article></body></html>""")
        val post = extractor.extract(url())
        val text = post.text!!
        (1..4).forEach { assertTrue(text, text.contains("Párrafo $it de la noticia")) }
        listOf("Ana Autora", "Linkedin", "publicaciones", "Otro artículo relacionado", "En Xataka").forEach { assertFalse(text, text.contains(it)) }
        assertTrue(text, text.contains("Pie de la foto")) // una figura con su pie no es una caja de enlaces
        // Las fotos de la noticia se quedan (también la de pie enlazado); la del autor y la del relacionado, no.
        assertEquals(listOf("/foto-de-la-noticia.jpg", "/esquema.jpg").map { server.url(it).toString() }, post.media.map { it.url })
    }

    @Test fun blogger_front_page_keeps_titles_links_and_summaries() = runTest {
        // Como la portada de Blogger: tarjetas div.adb-card con un enlace vacío encima (título en aria-label), fecha y resumen.
        val cards = (1..4).joinToString("") {
            """<div class="adb-card"><a aria-label="Post número $it" class="adb-card__href" href="/2026/10/post-$it.html"></a>
               <div class="adb-card__content"><div class="adb-card__title">Post número $it</div><div class="adb-card__info"><p>15 October 2026</p></div>
               <div class="adb-card__description"><p>Posted by the team. Resumen del post número $it, cortado por la web ...</p></div></div></div>"""
        }
        serve("""<html><body><div class="widget Blog"><div class="posts-container">$cards</div></div></body></html>""")
        val text = extractor.extract(url()).text!!
        (1..4).forEach {
            assertTrue(text, text.contains("- [Post número $it](${server.url("/2026/10/post-$it.html")}) — Posted by the team. Resumen del post número $it"))
        }
        assertFalse(text, text.contains("15 October")) // la fecha es corta: no es el resumen
    }

    @Test fun page_that_is_only_a_list_of_links_keeps_the_list() = runTest {
        // Como danluu.com: sin un solo <p>, solo fechas y enlaces a cada entrada.
        val items = (1..12).joinToString("") { "<li><d>0$it/26</d><a href=/post-$it/>Título de la entrada número $it</a></li>" }
        serve("<style>li{display:flex}</style><ul>$items</ul>")
        val post = extractor.extract(url())
        assertTrue(post.complete)
        assertTrue(post.text, post.text!!.contains("[Título de la entrada número 7](${server.url("/post-7/")})"))
    }

    @Test fun front_page_of_headline_cards_keeps_the_headlines_not_one_byline() = runTest {
        // Como la portada de Xataka: tarjetas con solo titular (h3 > a, o a > h2 con miniatura), una tarjeta de autor y un
        // único «shot» con párrafo, autor y hora, que antes se quedaba como todo el texto.
        val cards = (1..5).joinToString("") { "<article><h3><a href=/n/$it>Titular de portada $it</a></h3></article>" }
        serve("""<html><body>
            <article><a href=/lead><img src=/thumb.jpg width=600 height=400><h2>Titular principal</h2></a></article>$cards
            <article><a href=/autor/ana>Ana Autora</a></article>
            <div class="shot"><span><a href=/autor/ana>Ana Autora</a></span><a href=/s><time>19:45</time></a>
            <p>${"Un texto breve de la portada que no es el artículo que se quería guardar. ".repeat(4)}</p></div>
            </body></html>""")
        val post = extractor.extract(url())
        val text = post.text!!
        assertTrue(text, text.startsWith("- [Titular principal](${server.url("/lead")})"))
        (1..5).forEach { assertTrue(text, text.contains("- [Titular de portada $it](${server.url("/n/$it")})")) }
        listOf("Ana Autora", "19:45", "Un texto breve").forEach { assertFalse(text, text.contains(it)) }
        assertTrue(post.media.isEmpty()) // la miniatura de una tarjeta no es contenido
    }

    @Test fun longest_of_several_articles_wins_and_lazy_images_use_data_src() = runTest {
        val para = "<p>" + "Texto del artículo principal con frases de verdad. ".repeat(6) + "</p>"
        serve("""<html><body>
            <article><p>Una tarjeta de otro artículo con un resumen corto.</p></article>
            <article>$para$para<img data-src="/lazy.jpg" src="data:image/gif;base64,R0lGOD"></article>
            </body></html>""")
        val post = extractor.extract(url())
        assertTrue(post.text!!.startsWith("Texto del artículo principal"))
        assertFalse(post.text!!.contains("tarjeta"))
        assertEquals(listOf(server.url("/lazy.jpg").toString()), post.media.map { it.url })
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
