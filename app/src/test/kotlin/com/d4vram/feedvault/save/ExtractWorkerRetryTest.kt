package com.d4vram.feedvault.save

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractWorkerRetryTest {
    @Test fun client_errors_are_permanent_but_rate_limits_and_network_errors_are_not() {
        fun e(m: String) = com.d4vram.feedvault.extract.ExtractionException(m)
        assertTrue(ExtractWorker.isPermanent(e("[facebook] 1: No video found · HTTP 400")))
        assertTrue(ExtractWorker.isPermanent(e("HTTP 404")))
        assertFalse(ExtractWorker.isPermanent(e("HTTP 429")))
        assertFalse(ExtractWorker.isPermanent(e("HTTP 503")))
        assertFalse(ExtractWorker.isPermanent(java.io.IOException("timeout")))
    }
}
