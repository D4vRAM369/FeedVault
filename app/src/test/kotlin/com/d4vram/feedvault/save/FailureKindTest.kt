package com.d4vram.feedvault.save

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureKindTest {
    @Test fun reasons_map_to_what_they_mean() {
        val cases = mapOf(
            "HTTP 404" to FailureKind.GONE,
            "HTTP 410" to FailureKind.GONE,
            "HTTP 403" to FailureKind.PRIVATE,
            "HTTP 403; oEmbed empty" to FailureKind.PRIVATE,
            "ERROR: [instagram] abc: Requested content is not available, rate-limit reached or login required" to FailureKind.PRIVATE,
            "HTTP 403 · HTTP 503" to FailureKind.PRIVATE, // manda el que no tiene vuelta atrás
            REASON_EMPTY_PAGE to FailureKind.EMPTY_PAGE,
            REASON_ANTIBOT to FailureKind.ANTIBOT,
            "HTTP 400" to FailureKind.REJECTED, // Facebook a quien no es navegador: se arregla en FeedVault
            "HTTP 429" to FailureKind.TEMPORARY,
            "HTTP 503" to FailureKind.TEMPORARY,
            REASON_NETWORK to FailureKind.TEMPORARY,
            "timeout" to FailureKind.TEMPORARY,
            "Unable to resolve host \"x.com\"" to FailureKind.TEMPORARY,
            "Value <html> of type java.lang.String cannot be converted to JSONObject" to FailureKind.UNKNOWN,
            "NoClassDefFoundError: org/apache/commons/compress" to FailureKind.UNKNOWN,
            REASON_PAUSED to FailureKind.PAUSED,
            REASON_INTERRUPTED to FailureKind.INTERRUPTED,
        )
        cases.forEach { (reason, kind) -> assertEquals(reason, kind, FailureKind.of(reason)) }
        assertNull(FailureKind.of(null))
        assertNull(FailureKind.of(" "))
    }

    @Test fun issue_only_when_feedvault_could_fix_it() {
        assertEquals(setOf(FailureKind.REJECTED, FailureKind.UNKNOWN), FailureKind.entries.filter { it.fixable }.toSet())
        assertFalse(FailureKind.GONE.fixable)
        assertFalse(FailureKind.PRIVATE.fixable)
        assertTrue(FailureKind.REJECTED.dead)
        assertFalse(FailureKind.TEMPORARY.dead)
    }

    @Test fun http_code_is_named_without_the_rest() =
        assertEquals("HTTP 400", FailureKind.httpCode("Facebook: HTTP 400 · something"))
}
