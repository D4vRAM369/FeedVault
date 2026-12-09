package com.d4vram.feedvault.save

import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlNormalizerTest {
    @Test fun first_url_inside_text() = assertEquals("https://x.com/a/status/1", UrlNormalizer.firstUrl("Mira esto https://x.com/a/status/1 vía @b"))
    @Test fun no_url_returns_null() = assertNull(UrlNormalizer.firstUrl("solo texto"))
    @Test fun first_of_two_urls() = assertEquals("https://a.com/1", UrlNormalizer.firstUrl("https://a.com/1 y https://b.com/2"))
    @Test fun trailing_punctuation_trimmed() = assertEquals("https://a.com/1", UrlNormalizer.firstUrl("(ver https://a.com/1)."))
    @Test fun twitter_and_x_are_same() = assertEquals(UrlNormalizer.canonicalize("https://twitter.com/a/status/1?s=20&t=abc"), UrlNormalizer.canonicalize("https://x.com/a/status/1"))
    @Test fun threads_net_to_com() = assertEquals("https://threads.com/@a/post/XYZ", UrlNormalizer.canonicalize("https://www.threads.net/@a/post/XYZ?xmt=1"))
    @Test fun instagram_tracking_removed() = assertEquals("https://instagram.com/p/ABC", UrlNormalizer.canonicalize("https://www.instagram.com/p/ABC/?igsh=zz&utm_source=ig"))
    @Test fun youtu_be_expanded() = assertEquals("https://youtube.com/watch?v=ID1", UrlNormalizer.canonicalize("https://youtu.be/ID1?si=qq"))
    @Test fun shorts_kept() = assertEquals("https://youtube.com/shorts/ID1", UrlNormalizer.canonicalize("https://m.youtube.com/shorts/ID1?si=qq"))
    @Test fun youtube_t_param_kept() = assertEquals("https://youtube.com/watch?t=30&v=ID1", UrlNormalizer.canonicalize("https://www.youtube.com/watch?v=ID1&t=30"))
    @Test fun threads_link_wrapper_unwrapped() = assertEquals("https://example.com/a", UrlNormalizer.canonicalize("https://l.threads.com/?u=https%3A%2F%2Fexample.com%2Fa%3Futm_source%3Dthreads"))
    @Test fun fragment_removed_and_params_sorted() = assertEquals("https://blog.example.com/p?a=1&b=2", UrlNormalizer.canonicalize("http://blog.example.com/p/?b=2&a=1#top"))
    @Test fun root_path_kept() = assertEquals("https://example.com/", UrlNormalizer.canonicalize("https://example.com/"))
    @Test fun non_http_rejected() = assertNull(UrlNormalizer.canonicalize("ftp://a.com/x"))
    @Test fun garbage_rejected() = assertNull(UrlNormalizer.canonicalize("no es una url"))
    @Test fun facebook_mibextid_removed() = assertEquals("https://facebook.com/reel/1129", UrlNormalizer.canonicalize("https://www.facebook.com/reel/1129/?mibextid=rS40aB7S"))
    @Test fun pinterest_country_and_share_params_removed() = assertEquals(
        "https://pinterest.com/pin/713187291001543425",
        UrlNormalizer.canonicalize("https://es.pinterest.com/pin/713187291001543425/sent/?invite_code=a5&sender=72&sfo=1"),
    )
    @Test fun pinterest_slug_removed() = assertEquals(
        "https://pinterest.com/pin/713187291001543425",
        UrlNormalizer.canonicalize("https://www.pinterest.es/pin/celtic-knot-on-black--713187291001543425/"),
    )
    @Test fun x_status_drops_all_params() = assertEquals("https://x.com/a/status/1", UrlNormalizer.canonicalize("https://x.com/a/status/1?a=wsin38&s=09&lang=es"))
    @Test fun reddit_post_drops_slug_and_params() = assertEquals(
        "https://reddit.com/r/espanahabla/comments/1ycay06",
        // El enlace de compartir redirige con el título doblemente codificado.
        UrlNormalizer.canonicalize("https://www.reddit.com/r/espanahabla/comments/1ycay06/el_que_campa%25C3%25B1a/?share_id=x&utm_source=share"),
    )
    @Test fun reddit_slug_never_survives_any_encoding() {
        // Ningún slug (ni crudo, ni %C3, ni %25C3) llega a la URL guardada: si llegara, cada codificación sería un duplicado.
        for (slug in listOf("campaña", "campa%C3%B1a", "campa%25C3%25B1a", "campa%2525C3%2525B1a")) assertEquals(
            "https://reddit.com/r/a/comments/1y",
            UrlNormalizer.canonicalize("https://old.reddit.com/r/a/comments/1y/$slug/"),
        )
    }
    @Test fun short_links_detected() {
        assertTrue(UrlNormalizer.isShortLink("https://qr.ae/pAbC12"))
        assertTrue(UrlNormalizer.isShortLink("https://reddit.com/r/espanahabla/s/mYMNaerMGk"))
        assertTrue(UrlNormalizer.isShortLink("https://pin.it/6wtJyLGkM"))
        assertTrue(UrlNormalizer.isShortLink("https://redd.it/1y9iip4"))
        assertTrue(UrlNormalizer.isShortLink("https://vm.tiktok.com/ZMabc"))
        assertTrue(UrlNormalizer.isShortLink("https://tiktok.com/t/ZT8abc"))
        assertTrue(UrlNormalizer.isShortLink("https://fb.watch/abc123"))
        assertTrue(UrlNormalizer.isShortLink("https://facebook.com/share/r/1AbCdEf"))
    }
    @Test fun full_links_are_not_short() {
        // Si una URL normal redirige (p. ej. a un login), no se adopta: dos posts distintos se fusionarían.
        assertFalse(UrlNormalizer.isShortLink("https://instagram.com/p/DgfsMzmm5pY"))
        assertFalse(UrlNormalizer.isShortLink("https://reddit.com/r/espanahabla/comments/1y9iip4/titulo"))
        assertFalse(UrlNormalizer.isShortLink("https://example.com/s/abc"))
        assertFalse(UrlNormalizer.isShortLink("https://tiktok.com/@tiktok/video/7502551047378832671"))
    }
    @Test fun quora_drops_its_share_parameters() {
        // srid/share identifican a quien lo compartió; ninguno cambia el post.
        assertEquals(
            "https://es.quora.com/profile/Autora/Mi-gato-Robin",
            UrlNormalizer.canonicalize("https://es.quora.com/profile/Autora/Mi-gato-Robin?ch=18&oid=251400535&share=7723ed7f&srid=h7bNF8&target_type=post"),
        )
        assertEquals("https://quora.com/How-do-bees-make-honey/answer/Ana-Example", UrlNormalizer.canonicalize("https://www.quora.com/How-do-bees-make-honey/answer/Ana-Example?ch=10&share=1&srid=abc"))
    }

    @Test fun network_detection() {
        assertEquals(Network.X, Network.fromCanonicalUrl("https://x.com/a/status/1"))
        assertEquals(Network.THREADS, Network.fromCanonicalUrl("https://threads.com/@a/post/XYZ"))
        assertEquals(Network.YOUTUBE, Network.fromCanonicalUrl("https://youtube.com/shorts/ID1"))
        assertEquals(Network.REDDIT, Network.fromCanonicalUrl("https://old.reddit.com/r/a/comments/1"))
        assertEquals(Network.BLUESKY, Network.fromCanonicalUrl("https://bsky.app/profile/a/post/1"))
        assertEquals(Network.PINTEREST, Network.fromCanonicalUrl("https://pinterest.es/pin/1"))
        assertEquals(Network.TIKTOK, Network.fromCanonicalUrl("https://tiktok.com/@tiktok/video/1"))
        assertEquals(Network.TIKTOK, Network.fromCanonicalUrl("https://vm.tiktok.com/ZMabc/"))
        assertEquals(Network.FACEBOOK, Network.fromCanonicalUrl("https://facebook.com/reel/1129"))
        assertEquals(Network.FACEBOOK, Network.fromCanonicalUrl("https://fb.watch/abc123"))
        assertEquals(Network.WEB, Network.fromCanonicalUrl("https://blog.example.com/p"))
    }

    @Test fun tiktok_video_drops_its_share_parameters() {
        // _r, _t cambian en cada compartido: sin quitarlos, el mismo vídeo se guardaría dos veces.
        assertEquals(
            "https://tiktok.com/@glowcanario/video/7693857612848270614",
            UrlNormalizer.canonicalize("https://www.tiktok.com/@glowcanario/video/7693857612848270614?_r=1&_t=ZG-9BxXoBZbqm9&is_from_webapp=1"),
        )
    }
}
