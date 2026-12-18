package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json es de Android: Robolectric pone la implementación real en la JVM. */
@RunWith(RobolectricTestRunner::class)
class OriginalCheckTest {
    private val server = MockWebServer()
    private lateinit var base: String
    private lateinit var check: OriginalCheck
    /** Ruta (sin query) → respuesta. Lo que no esté, 404. */
    private val routes = mutableMapOf<String, MockResponse>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = routes[request.requestUrl!!.encodedPath] ?: MockResponse().setResponseCode(404)
        }
        server.start()
        base = server.url("/").toString().trimEnd('/')
        check = OriginalCheck(Http.client(), xBase = base, bskyBase = base, youtubeBase = base)
    }
    @After fun tearDown() = server.shutdown()

    private fun route(path: String, code: Int = 200, body: String = "{}", location: String? = null) {
        routes[path] = MockResponse().setResponseCode(code).setBody(body).apply { location?.let { setHeader("Location", it) } }
    }
    private fun post(url: String, network: Network) = Post(
        canonicalUrl = url, originalUrl = url, network = network, title = null, text = null, authorName = null,
        authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = 1, status = SaveStatus.OK,
        failureReason = null, categoryId = null,
    )
    private val tweet = post("https://x.com/ana/status/123", Network.X)
    private val skeet = post("https://bsky.app/profile/ana.bsky.social/post/3abc", Network.BLUESKY)

    @Test fun x_gone_on_404_or_tombstone_alive_on_tweet_unknown_on_429() = runTest {
        route("/tweet-result", 404); assertEquals(Verdict.GONE, check.check(tweet))
        route("/tweet-result", body = """{"__typename":"TweetTombstone"}"""); assertEquals(Verdict.GONE, check.check(tweet))
        route("/tweet-result", body = """{"__typename":"Tweet","text":"hola"}"""); assertEquals(Verdict.ALIVE, check.check(tweet))
        route("/tweet-result", 429); assertEquals(Verdict.UNKNOWN, check.check(tweet))
    }

    @Test fun bluesky_not_found_is_gone_only_if_the_handle_still_resolves() = runTest {
        route("/xrpc/app.bsky.feed.getPostThread", body = """{"thread":{"post":{"uri":"at://x"}}}""")
        assertEquals(Verdict.ALIVE, check.check(skeet))
        route("/xrpc/app.bsky.feed.getPostThread", 400, """{"error":"NotFound","message":"Post not found"}""")
        route("/xrpc/com.atproto.identity.resolveHandle", body = """{"did":"did:plc:abc"}""")
        assertEquals(Verdict.GONE, check.check(skeet))
        // El nombre ya no resuelve: ¿lo cambió o borró la cuenta? No se sabe.
        route("/xrpc/com.atproto.identity.resolveHandle", 400, """{"error":"InvalidRequest"}""")
        assertEquals(Verdict.UNKNOWN, check.check(skeet))
        route("/xrpc/app.bsky.feed.getPostThread", 500)
        assertEquals(Verdict.UNKNOWN, check.check(skeet))
    }

    @Test fun mastodon_by_status_api() = runTest {
        val toot = post("$base/@ana/112233", Network.MASTODON)
        route("/api/v1/statuses/112233", 404); assertEquals(Verdict.GONE, check.check(toot))
        route("/api/v1/statuses/112233"); assertEquals(Verdict.ALIVE, check.check(toot))
    }

    @Test fun youtube_by_oembed_only_404_is_gone() = runTest {
        val video = post("https://youtube.com/watch?v=abcdefghijk", Network.YOUTUBE)
        route("/oembed", 404); assertEquals(Verdict.GONE, check.check(video))
        route("/oembed", 401); assertEquals(Verdict.UNKNOWN, check.check(video))
        route("/oembed"); assertEquals(Verdict.ALIVE, check.check(video))
    }

    @Test fun web_redirect_to_another_port_cannot_mark_the_original_as_deleted() = runTest {
        MockWebServer().use { other ->
            other.enqueue(MockResponse().setResponseCode(404))
            route("/post", 302, location = other.url("/login").toString())
            assertEquals(Verdict.UNKNOWN, check.check(post("$base/post", Network.WEB)))
            assertEquals(0, other.requestCount)
        }
    }

    @Test fun web_page_404_or_410_is_gone_redirect_elsewhere_or_403_unknown() = runTest {
        val page = post("$base/blog/post", Network.WEB)
        route("/blog/post", 410); assertEquals(Verdict.GONE, check.check(page))
        route("/blog/post", 404); assertEquals(Verdict.GONE, check.check(page))
        route("/blog/post", 403); assertEquals(Verdict.UNKNOWN, check.check(page))
        route("/blog/post", 302, location = "https://login.example.com/"); assertEquals(Verdict.UNKNOWN, check.check(page))
        // Misma web: la redirección (barra final, https) se sigue.
        route("/blog/post", 301, location = "$base/blog/post/"); route("/blog/post/"); assertEquals(Verdict.ALIVE, check.check(page))
    }

    @Test fun networks_without_a_clear_signal_are_never_asked() = runTest {
        assertEquals(Verdict.UNKNOWN, check.check(post("https://reddit.com/r/a/comments/x/", Network.REDDIT)))
        assertEquals(0, server.requestCount)
    }

    @Test fun network_error_is_unknown() = runTest {
        server.shutdown()
        assertEquals(Verdict.UNKNOWN, check.check(tweet))
    }
}
