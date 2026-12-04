package com.d4vram.feedvault.share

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
}
