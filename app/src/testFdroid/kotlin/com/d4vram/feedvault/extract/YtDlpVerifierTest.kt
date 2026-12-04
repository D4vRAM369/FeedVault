package com.d4vram.feedvault.extract

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Con la release 2026.11.23 real de yt-dlp: su SHA2-256SUMS, su firma y la clave pública que va en la app. */
class YtDlpVerifierTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/ytdlp/$name")!!.readBytes()
    private fun key() = File("src/fdroid/assets/yt-dlp-public.key").inputStream()
    private val sums = fixture("SHA2-256SUMS")
    private val sig = fixture("SHA2-256SUMS.sig")

    @Test fun official_sums_are_signed_by_ytdlp() {
        assertTrue(YtDlpVerifier.signatureValid(sums, sig, key()))
    }

    @Test fun one_changed_byte_breaks_the_signature() {
        val tampered = sums.copyOf().also { it[0] = (it[0] + 1).toByte() }
        assertFalse(YtDlpVerifier.signatureValid(tampered, sig, key()))
    }

    @Test fun garbage_signature_is_rejected_not_thrown() {
        assertFalse(YtDlpVerifier.signatureValid(sums, ByteArray(40) { 7 }, key()))
    }

    @Test fun picks_the_zipapp_line_not_the_exe() {
        assertEquals("e8665ed64d6b9172773e812f891fb707a0cb1ee8d9ef4fc1acb00cabee4c5256", YtDlpVerifier.expectedSha256(String(sums), "yt-dlp"))
        assertNull(YtDlpVerifier.expectedSha256(String(sums), "nope"))
    }

    @Test fun sha256_is_lowercase_hex() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", YtDlpVerifier.sha256(ByteArray(0)))
    }
}
