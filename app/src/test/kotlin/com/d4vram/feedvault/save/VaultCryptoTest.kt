package com.d4vram.feedvault.save

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VaultCryptoTest {
    private val password = "correct horse".toCharArray()
    private val plain = Random(42).nextBytes(3 * 1024 * 1024 + 512 * 1024) // 3,5 MiB: 4 bloques

    @Before
    fun fastArgon() { VaultCrypto.argonMemoryKiB = 1024; VaultCrypto.argonIterations = 1 }

    private fun encrypt(data: ByteArray, pw: CharArray = password): ByteArray =
        ByteArrayOutputStream().also { out -> VaultCrypto.encrypting(out, pw).use { it.write(data) } }.toByteArray()

    private fun decrypt(data: ByteArray, pw: CharArray = password): ByteArray =
        VaultCrypto.decrypting(ByteArrayInputStream(data), pw).use { it.readBytes() }

    @Test
    fun roundTrip_multiChunk() = assertArrayEquals(plain, decrypt(encrypt(plain)))

    @Test
    fun roundTrip_empty() = assertArrayEquals(ByteArray(0), decrypt(encrypt(ByteArray(0))))

    @Test
    fun roundTrip_exactChunkSize() {
        val data = Random(1).nextBytes(VaultCrypto.CHUNK)
        assertArrayEquals(data, decrypt(encrypt(data)))
    }

    @Test
    fun wrongPassword_throwsWrongPassword() {
        val enc = encrypt(plain)
        assertThrows(WrongPasswordException::class.java) { decrypt(enc, "nope".toCharArray()) }
    }

    @Test
    fun truncated_throws() {
        val enc = encrypt(plain)
        val cut = enc.copyOf(enc.size - (VaultCrypto.CHUNK / 2)) // sin el bloque final entero
        val e = assertThrows(BackupException::class.java) { decrypt(cut) }
        assertFalse(e is WrongPasswordException)
    }

    @Test
    fun tampered_throws() {
        val enc = encrypt(plain)
        enc[enc.size - 100] = (enc[enc.size - 100].toInt() xor 1).toByte()
        assertThrows(BackupException::class.java) { decrypt(enc) }
    }

    @Test
    fun hugeArgonMemoryInHeader_rejectedNotOom() {
        val enc = encrypt(plain)
        // Cabecera manipulada: pide 1 GiB de memoria (bytes 6..9). Debe fallar limpio, sin OutOfMemoryError.
        java.nio.ByteBuffer.wrap(enc).putInt(6, 1_048_576)
        val e = assertThrows(BackupException::class.java) { decrypt(enc) }
        assertFalse(e is WrongPasswordException)
    }

    @Test
    fun isEncrypted_detectsMagic() {
        assertTrue(VaultCrypto.isEncrypted(encrypt(plain).copyOf(8)))
        assertFalse(VaultCrypto.isEncrypted(byteArrayOf(0x50, 0x4B, 3, 4))) // «PK»: un ZIP normal
    }
}
