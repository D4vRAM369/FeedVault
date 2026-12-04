package com.d4vram.feedvault.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureStorageTest {
    @Test fun quora_and_its_consent_manager_keep_their_storage() {
        assertTrue(keepsStorage("https://es.quora.com"))
        assertTrue(keepsStorage("https://www.quora.com"))
        assertTrue(keepsStorage("https://cdn.cookielaw.org"))
    }

    @Test fun everything_else_is_wiped() {
        assertFalse(keepsStorage("https://www.reddit.com"))
        assertFalse(keepsStorage("https://www.threads.com"))
        assertFalse(keepsStorage("https://notquora.com"))
    }

    @Test fun quora_cookies_are_kept_for_every_subdomain_and_the_page_wins() {
        val kept = keptQuoraCookies(listOf("OptanonConsent=old; m-b=1", null, "OptanonConsent=new; OptanonAlertBoxClosed=2026"))
        assertEquals(
            listOf(
                "OptanonConsent=new; Domain=quora.com; Path=/; Max-Age=31536000; Secure",
                "m-b=1; Domain=quora.com; Path=/; Max-Age=31536000; Secure",
                "OptanonAlertBoxClosed=2026; Domain=quora.com; Path=/; Max-Age=31536000; Secure",
            ),
            kept,
        )
        assertTrue(keepsStorage("https://espaciodeqeqe.quora.com"))
    }
}
