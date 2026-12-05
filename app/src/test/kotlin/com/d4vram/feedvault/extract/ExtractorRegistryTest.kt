package com.d4vram.feedvault.extract

import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractorRegistryTest {
    private class Fake(override val network: Network, private val host: String?, private val fails: Boolean) : Extractor {
        override fun canHandle(url: String) = host == null || url.contains(host)
        override suspend fun extract(url: String): ExtractedPost {
            if (fails) throw ExtractionException("$network falló")
            return ExtractedPost(network, title = network.name, text = null, authorName = null, authorHandle = null, publishedAt = null, media = emptyList())
        }
    }

    @Test fun specific_failure_uses_generic_and_flags_fallback() = runTest {
        val registry = ExtractorRegistry(listOf(Fake(Network.X, "x.com", fails = true)), Fake(Network.WEB, null, fails = false))
        val result = registry.extract("https://x.com/a/status/1")
        assertEquals("WEB", result.post.title)
        assertTrue(result.usedFallback)
    }

    @Test fun specific_success_is_used() = runTest {
        val registry = ExtractorRegistry(listOf(Fake(Network.X, "x.com", fails = false)), Fake(Network.WEB, null, fails = false))
        val result = registry.extract("https://x.com/a/status/1")
        assertEquals("X", result.post.title)
        assertFalse(result.usedFallback)
    }

    @Test fun no_specific_extractor_uses_generic_without_fallback_flag() = runTest {
        val registry = ExtractorRegistry(listOf(Fake(Network.X, "x.com", fails = false)), Fake(Network.WEB, null, fails = false))
        val result = registry.extract("https://blog.example.com/p")
        assertEquals("WEB", result.post.title)
        assertFalse(result.usedFallback)
    }

    @Test(expected = ExtractionException::class)
    fun both_failing_throws() = runTest {
        val registry = ExtractorRegistry(listOf(Fake(Network.X, "x.com", fails = true)), Fake(Network.WEB, null, fails = true))
        registry.extract("https://x.com/a/status/1")
    }

    @Test fun both_failing_reports_the_specific_reason_too() = runTest {
        // Facebook: yt-dlp dice por qué no pudo; el «HTTP 400» del genérico solo no explica nada.
        val registry = ExtractorRegistry(listOf(Fake(Network.FACEBOOK, "facebook.com", fails = true)), Fake(Network.WEB, null, fails = true))
        val error = runCatching { registry.extract("https://facebook.com/share/p/1") }.exceptionOrNull()
        assertTrue(error is ExtractionException)
        assertEquals("FACEBOOK falló · WEB falló", error!!.message)
    }

    @Test fun a_long_specific_reason_keeps_only_its_first_sentence() = runTest {
        val ytDlp = object : Extractor {
            override val network = Network.FACEBOOK
            override fun canHandle(url: String) = true
            override suspend fun extract(url: String): ExtractedPost =
                throw ExtractionException("[facebook] 123: No video found. Check if this post is accessible in your browser without being logged-in. See the FAQ")
        }
        val error = runCatching { ExtractorRegistry(listOf(ytDlp), Fake(Network.WEB, null, fails = true)).extract("https://facebook.com/share/p/1") }.exceptionOrNull()
        assertEquals("[facebook] 123: No video found · WEB falló", error!!.message)
    }

    @Test fun failed_specific_hands_over_to_the_next_one_before_generic() = runTest {
        val registry = ExtractorRegistry(
            listOf(Fake(Network.INSTAGRAM, "instagram.com", fails = true), Fake(Network.TIKTOK, "instagram.com", fails = false)),
            Fake(Network.WEB, null, fails = false),
        )
        val result = registry.extract("https://instagram.com/reel/abc")
        assertEquals("TIKTOK", result.post.title)
        assertFalse(result.usedFallback)
    }

    @Test fun all_specifics_failing_keeps_the_last_reason() = runTest {
        val registry = ExtractorRegistry(
            listOf(Fake(Network.INSTAGRAM, "instagram.com", fails = true), Fake(Network.TIKTOK, "instagram.com", fails = true)),
            Fake(Network.WEB, null, fails = false),
        )
        val result = registry.extract("https://instagram.com/reel/abc")
        assertEquals("WEB", result.post.title)
        assertEquals("TIKTOK falló", result.fallbackReason)
    }

    private fun incomplete(network: Network) = object : Extractor {
        override val network = network
        override fun canHandle(url: String) = true
        override suspend fun extract(url: String) =
            ExtractedPost(network, title = network.name, text = null, authorName = null, authorHandle = null, publishedAt = null, media = emptyList(), complete = false)
    }

    @Test fun incomplete_specific_lets_the_next_one_try() = runTest {
        // Reel cuya página de incrustar no trae el vídeo: yt-dlp sí puede.
        val registry = ExtractorRegistry(listOf(incomplete(Network.INSTAGRAM), Fake(Network.TIKTOK, "instagram.com", fails = false)), Fake(Network.WEB, null, fails = false))
        assertEquals("TIKTOK", registry.extract("https://instagram.com/reel/abc").post.title)
    }

    @Test fun incomplete_specific_is_kept_if_the_next_ones_fail() = runTest {
        val registry = ExtractorRegistry(listOf(incomplete(Network.INSTAGRAM), Fake(Network.TIKTOK, "instagram.com", fails = true)), Fake(Network.WEB, null, fails = false))
        val result = registry.extract("https://instagram.com/reel/abc")
        assertEquals("INSTAGRAM", result.post.title)
        assertFalse(result.usedFallback)
        assertTrue(result.bySpecific)
    }

    @Test fun extractor_whose_library_fails_to_load_hands_over_to_generic() = runTest {
        val broken = object : Extractor {
            override val network = Network.INSTAGRAM
            override fun canHandle(url: String) = true
            override suspend fun extract(url: String): ExtractedPost = throw NoClassDefFoundError("o21")
        }
        val result = ExtractorRegistry(listOf(broken), Fake(Network.WEB, null, fails = false)).extract("https://instagram.com/reel/abc")
        assertEquals("WEB", result.post.title)
        assertEquals("NoClassDefFoundError", result.fallbackReason)
    }
}
