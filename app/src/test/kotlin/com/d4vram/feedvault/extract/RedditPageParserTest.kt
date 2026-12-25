package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.InlineMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Robolectric: org.json es de Android y en la JVM de los tests es un esqueleto vacío. */
@RunWith(RobolectricTestRunner::class)
class RedditPageParserTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/reddit/$name")!!.readText()

    @Test fun text_post_keeps_paragraphs_author_and_date() {
        val post = RedditPageParser.parse(fixture("page_text.html"))
        assertEquals("Programación con IA: lo que aprendí", post.title)
        // Formato en Markdown (D-041): negrita, enlace relativo hecho absoluto, lista y cita.
        assertEquals("Primer párrafo del **post**, con [la wiki](https://www.reddit.com/r/test/wiki).\n\n- uno\n- dos\n\n> Una cita.\n\nÚltimo párrafo.", post.text)
        assertEquals("u/usuario_ejemplo", post.authorHandle)
        assertEquals("Discusión", post.flair)
        assertEquals(1796061845000L, post.publishedAt)
        assertEquals("https://www.reddit.com/r/ejemplo/comments/abc123/programacion_con_ia/", post.resolvedUrl)
        assertTrue(post.media.isEmpty())
        assertTrue(post.complete)
    }

    /** Página «Lite» que Reddit sirve a algunas visitas: `<article data-post-lite>` en vez de `<shreddit-post>` y sin og:. */
    @Test fun lite_page_text_post_is_read_complete() {
        val post = RedditPageParser.parse(fixture("page_lite_text.html"))
        assertEquals("Una pregunta de ejemplo", post.title)
        assertEquals("Primer párrafo con **negrita**.\n\nSegundo párrafo.", post.text) // sin el botón «Leer más»
        assertEquals("u/usuario_ejemplo", post.authorHandle)
        assertEquals(1796061845000L, post.publishedAt)
        assertEquals("https://www.reddit.com/r/ejemplo/comments/abc123/una_pregunta_de_ejemplo/", post.resolvedUrl)
        assertTrue(post.media.isEmpty())
        assertTrue(post.complete)
    }

    /** Lite con foto que el parser aún no sabe leer: se guarda, pero incompleto (PARCIAL), no como completo sin foto. */
    @Test fun lite_page_image_post_without_media_is_incomplete() {
        val html = fixture("page_lite_text.html").replace("&quot;type&quot;:&quot;text&quot;", "&quot;type&quot;:&quot;image&quot;")
        assertFalse(RedditPageParser.parse(html).complete)
    }

    @Test fun video_prefers_packaged_mp4_up_to_720p() {
        val video = RedditPageParser.parse(fixture("page_video.html")).media.single()
        assertEquals(MediaType.VIDEO, video.type)
        assertEquals("https://packaged-media.redd.it/vidid9/pb/m2-res_720p.mp4?s=y", video.url)
        assertTrue(video.audioUrls.isEmpty()) // el empaquetado ya lleva audio
    }

    @Test fun video_without_packaged_mp4_falls_back_to_dash_with_audio() {
        val html = """<shreddit-post post-title="t" content-href="https://v.redd.it/abc"><shreddit-player-2 src="x"></shreddit-player-2></shreddit-post>"""
        val video = RedditPageParser.parse(html).media.single()
        assertEquals("https://v.redd.it/abc/DASH_720.mp4", video.url)
        assertEquals("https://v.redd.it/abc/DASH_AUDIO_128.mp4", video.audioUrls.first())
    }

    @Test fun gallery_uses_full_size_images() {
        val html = """<shreddit-post post-title="g"><gallery-carousel><ul>
            <li><figure><img src="https://preview.redd.it/una-foto-v0-aaa111.jpeg?width=640&amp;s=1"></figure></li>
            <li><figure><img data-lazy-src="https://preview.redd.it/bbb222.png?width=640"></figure></li>
            </ul></gallery-carousel></shreddit-post>"""
        assertEquals(listOf("https://i.redd.it/aaa111.jpeg", "https://i.redd.it/bbb222.png"), RedditPageParser.parse(html).media.map { it.url })
    }

    @Test fun gallery_gif_is_kept_as_gif() {
        val html = """<shreddit-post post-title="g"><gallery-carousel><img src="https://preview.redd.it/aaa111.gif?width=640&amp;format=png8&amp;s=1"></gallery-carousel></shreddit-post>"""
        assertEquals(listOf(MediaType.GIF to "https://i.redd.it/aaa111.gif"), RedditPageParser.parse(html).media.map { it.type to it.url })
    }

    /** Fotos entre los párrafos: sueltas en el párrafo o en `figure` con enlace. La de portada (og:) no se repite. */
    private val bodyWithPhotos = """<p>Antes</p>
        <figure><a href="https://preview.redd.it/una-foto-v0-aaa111.jpeg?width=1080&amp;s=1"><img src="https://preview.redd.it/una-foto-v0-aaa111.jpeg?width=640&amp;s=2"></a><figcaption>Pie</figcaption></figure>
        <p>Medio <img src="https://www.redditstatic.com/emoji.png"><img src="https://i.redd.it/bbb222.png"> sigue</p><p>Después</p>"""
    private val inlineText = "Antes\n\n📷 1\n\nPie\n\nMedio \n📷 2\n sigue\n\nDespués"
    private val inlineUrls = listOf("https://i.redd.it/aaa111.jpeg", "https://i.redd.it/bbb222.png")

    @Test fun photos_inside_the_text_are_kept_in_place() {
        val post = RedditPageParser.parse("""<html><head><meta property="og:image" content="https://i.redd.it/portada.jpg"></head>
            <shreddit-post post-title="t"><div slot="text-body">$bodyWithPhotos</div></shreddit-post></html>""")
        assertEquals(inlineText, post.text)
        assertEquals(inlineUrls, post.media.map { it.url })
        assertEquals(listOf(0, 1), InlineMedia.split(post.text!!, post.media.size).filterIsInstance<InlineMedia.Part.Media>().map { it.index })
        assertTrue(post.complete)
    }

    @Test fun lite_page_keeps_photos_inside_the_text() {
        val post = RedditPageParser.parse("""<article data-post-lite="" data-faceplate-tracking-context='{"post":{"title":"t","type":"text"}}'>
            <div property="schema:articleBody">$bodyWithPhotos</div></article>""")
        assertEquals(inlineText, post.text)
        assertEquals(inlineUrls, post.media.map { it.url })
        assertTrue(post.complete)
    }

    @Test fun photo_inside_the_text_without_a_readable_address_is_incomplete() {
        val post = RedditPageParser.parse("""<shreddit-post post-title="t"><div slot="text-body"><p>Antes</p><figure><img src="data:image/gif;base64,R0"></figure></div></shreddit-post>""")
        assertEquals("Antes", post.text)
        assertFalse(post.complete)
    }

    @Test fun photo_marks_count_from_the_media_already_on_top() {
        val post = RedditPageParser.parse("""<shreddit-post post-title="t"><div slot="post-media-container"><img src="https://i.redd.it/arriba.jpg"></div>
            <div slot="text-body"><p>Antes</p><figure><img src="https://i.redd.it/dentro.jpg"></figure></div></shreddit-post>""")
        assertEquals("Antes\n\n📷 2", post.text)
        assertEquals(listOf("https://i.redd.it/arriba.jpg", "https://i.redd.it/dentro.jpg"), post.media.map { it.url })
    }

    @Test fun without_shreddit_post_uses_og_tags_and_is_incomplete() {
        val html = """<html><head><meta property="og:title" content="Solo og"><meta property="og:image" content="https://i.redd.it/x.jpg"></head></html>"""
        val post = RedditPageParser.parse(html)
        assertEquals("Solo og", post.title)
        assertEquals("https://i.redd.it/x.jpg", post.media.single().url)
        assertFalse(post.complete)
    }

    @Test(expected = ExtractionException::class) fun challenge_page_is_rejected() {
        RedditPageParser.parse("<html><head><title>Reddit</title></head><body><main></main></body></html>")
    }
}
