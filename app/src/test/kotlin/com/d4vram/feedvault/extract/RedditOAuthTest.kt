package com.d4vram.feedvault.extract

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.d4vram.feedvault.data.MediaType
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Reddit por la API oficial: token installed_client, caché, 401 y vuelta a la vía anónima. */
@RunWith(RobolectricTestRunner::class)
class RedditOAuthTest {
    private val server = MockWebServer()
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("reddit-test", Context.MODE_PRIVATE)
    private var clock = 1_000_000L
    private lateinit var auth: RedditAuth
    private lateinit var extractor: RedditExtractor
    private val postUrl = "https://www.reddit.com/r/prueba/comments/abc/titulo/"

    @Before fun setUp() {
        prefs.edit().clear().commit()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        auth = RedditAuth(Http.client(), "CLIENT", prefs, RedditAuth.userAgent("1.2.3", "someone"), tokenUrl = "$base/api/v1/access_token", now = { clock })
        extractor = RedditExtractor(Http.client(), base, auth, oauthUrl = base)
    }
    @After fun tearDown() = server.shutdown()

    private fun token(value: String = "T1") = server.enqueue(MockResponse().setBody("""{"access_token":"$value","token_type":"bearer","expires_in":3600}"""))
    private fun fixture(name: String) = server.enqueue(MockResponse().setBody(javaClass.getResource("/fixtures/reddit/$name")!!.readText()))

    @Test fun token_request_is_installed_client_with_honest_user_agent() = runTest {
        token(); fixture("self_post.json")
        extractor.extract(postUrl)
        val tokenReq = server.takeRequest()
        assertEquals("/api/v1/access_token", tokenReq.path)
        assertEquals("POST", tokenReq.method)
        assertEquals(okhttp3.Credentials.basic("CLIENT", ""), tokenReq.getHeader("Authorization"))
        val body = tokenReq.body.readUtf8()
        assertTrue(body, body.startsWith("grant_type=https%3A%2F%2Foauth.reddit.com%2Fgrants%2Finstalled_client&device_id="))
        assertEquals(24, body.substringAfter("device_id=").length)
        assertEquals("android:io.github.d4vram369.feedvault:v1.2.3 (by /u/someone)", tokenReq.getHeader("User-Agent"))
        val listing = server.takeRequest()
        assertEquals("/comments/abc?raw_json=1&limit=1&depth=1", listing.path)
        assertEquals("Bearer T1", listing.getHeader("Authorization"))
        assertEquals("android:io.github.d4vram369.feedvault:v1.2.3 (by /u/someone)", listing.getHeader("User-Agent"))
    }

    @Test fun token_is_cached_until_it_expires_and_device_id_is_kept() = runTest {
        token("T1"); fixture("self_post.json"); fixture("self_post.json")
        extractor.extract(postUrl); extractor.extract(postUrl)
        val first = server.takeRequest().body.readUtf8().substringAfter("device_id=")
        server.takeRequest(); assertEquals("Bearer T1", server.takeRequest().getHeader("Authorization"))
        clock += 3_600_000L // caducado
        token("T2"); fixture("self_post.json")
        extractor.extract(postUrl)
        assertEquals(first, server.takeRequest().body.readUtf8().substringAfter("device_id="))
        assertEquals("Bearer T2", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun unauthorized_refreshes_token_once() = runTest {
        token("T1"); server.enqueue(MockResponse().setResponseCode(401)); token("T2"); fixture("self_post.json")
        val post = extractor.extract(postUrl)
        server.takeRequest(); server.takeRequest(); server.takeRequest()
        assertEquals("Bearer T2", server.takeRequest().getHeader("Authorization"))
        assertEquals("Título del post", post.title)
    }

    @Test fun api_failure_falls_back_to_public_json() = runTest {
        server.enqueue(MockResponse().setResponseCode(500)) // token falla
        fixture("video.json")
        val post = extractor.extract(postUrl)
        server.takeRequest()
        assertEquals("/comments/abc/.json?raw_json=1&limit=1&depth=1", server.takeRequest().path)
        assertEquals(MediaType.VIDEO, post.media.single().type)
    }

    @Test fun api_video_post_keeps_video() = runTest {
        token(); fixture("video.json")
        val post = extractor.extract(postUrl)
        assertEquals(MediaType.VIDEO, post.media.single().type)
        assertTrue(post.media.single().url.contains("v.redd.it"))
    }
}
