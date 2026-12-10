package com.d4vram.feedvault.save

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

class WrongPasswordException : BackupException("Wrong password")

/**
 * Copia cifrada (.fvault): la contraseña se convierte en clave con **Argon2id** (lento y con mucha memoria
 * a propósito: probar contraseñas a lo bruto sale carísimo) y los datos se cifran con **AES-256-GCM**
 * (cifra y además detecta cualquier cambio).
 *
 * GCM de una sola pasada no sirve para copias de varios GB: Android guarda todo el texto descifrado en memoria
 * hasta comprobar la etiqueta del final. Por eso se cifra **por bloques de 1 MiB** (construcción «STREAM»):
 * cada bloque lleva su propio nonce (base XOR número de bloque) y, como datos asociados, la cabecera, su número
 * y si es el último. Así se detecta un bloque cambiado, reordenado, repetido o un archivo cortado.
 *
 * Formato: `FVENC` · versión(1) · memoria KiB(int) · iteraciones(int) · paralelismo(int) · salt(16) · nonce(12) · bloques.
 * Cada bloque = hasta [CHUNK] bytes cifrados + 16 de etiqueta. El último puede estar vacío.
 */
object VaultCrypto {
    const val CHUNK = 1024 * 1024
    private val MAGIC = "FVENC".toByteArray()
    private const val VERSION: Byte = 1
    private const val TAG_BYTES = 16
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val HEADER_BYTES = 5 + 1 + 12 + SALT_BYTES + NONCE_BYTES

    // ponytail: parámetros fijos (OWASP: 64 MiB, 3 pasadas); viajan en la cabecera, se pueden subir sin romper copias viejas.
    internal var argonMemoryKiB = 65_536
    internal var argonIterations = 3
    private const val ARGON_PARALLELISM = 1

    fun isEncrypted(head: ByteArray): Boolean = head.size >= MAGIC.size && head.copyOf(MAGIC.size).contentEquals(MAGIC)

    /** Lo que se escriba aquí sale cifrado en [out]. Hay que cerrarlo (escribe el bloque final). */
    fun encrypting(out: OutputStream, password: CharArray): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).put(VERSION)
            .putInt(argonMemoryKiB).putInt(argonIterations).putInt(ARGON_PARALLELISM).put(salt).put(nonce).array()
        out.write(header)
        val key = deriveKey(password, salt, argonMemoryKiB, argonIterations, ARGON_PARALLELISM)
        return EncryptingStream(out, ChunkCipher(key, nonce, header))
    }

    /** Devuelve los datos descifrados. Contraseña mala → [WrongPasswordException]; archivo dañado → [BackupException]. */
    fun decrypting(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        val header = ByteArray(HEADER_BYTES)
        try { data.readFully(header) } catch (_: EOFException) { throw BackupException("Not an encrypted FeedVault backup") }
        if (!isEncrypted(header)) throw BackupException("Not an encrypted FeedVault backup")
        val b = ByteBuffer.wrap(header, MAGIC.size, HEADER_BYTES - MAGIC.size)
        if (b.get() != VERSION) throw BackupException("Backup from a newer version")
        val memory = b.int; val iterations = b.int; val parallelism = b.int
        // Una cabecera manipulada (un archivo que te manda otro) no puede pedir 1 GB de RAM ni minutos de CPU:
        // Argon2 reserva esa memoria en el heap y un OutOfMemoryError tiraría la app. Hoy usamos 64 MiB; hay margen ×4.
        if (memory !in 8..262_144 || iterations !in 1..6 || parallelism !in 1..4) throw BackupException("Damaged file")
        val salt = ByteArray(SALT_BYTES).also(b::get)
        val nonce = ByteArray(NONCE_BYTES).also(b::get)
        val key = deriveKey(password, salt, memory, iterations, parallelism)
        return DecryptingStream(input, ChunkCipher(key, nonce, header))
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, memory: Int, iterations: Int, parallelism: Int): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt).withMemoryAsKB(memory).withIterations(iterations).withParallelism(parallelism).build()
        return try {
            ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(password, it) }
        } catch (_: OutOfMemoryError) {
            throw BackupException("Not enough memory to open this backup") // móvil con poco heap: aviso, no cierre
        }
    }

    private class ChunkCipher(key: ByteArray, private val nonce: ByteArray, private val header: ByteArray) {
        // ponytail: SecretKeySpec guarda su propia copia de la clave y no se puede borrar; en la JVM es lo normal.
        private val spec = SecretKeySpec(key, "AES").also { key.fill(0) }
        private var index = 0L

        fun process(mode: Int, input: ByteArray, length: Int, last: Boolean): ByteArray {
            val iv = nonce.copyOf()
            for (i in 0 until 8) iv[NONCE_BYTES - 1 - i] = (iv[NONCE_BYTES - 1 - i].toInt() xor (index ushr (8 * i)).toInt()).toByte()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, spec, GCMParameterSpec(TAG_BYTES * 8, iv))
            cipher.updateAAD(header)
            cipher.updateAAD(ByteBuffer.allocate(9).putLong(index).put(if (last) 1 else 0).array())
            index++
            return cipher.doFinal(input, 0, length)
        }

        val first get() = index == 0L
    }

    private class EncryptingStream(out: OutputStream, private val cipher: ChunkCipher) : FilterOutputStream(out) {
        private val buffer = ByteArray(CHUNK)
        private var filled = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var pos = off
            val end = off + len
            while (pos < end) {
                // Un bloque lleno solo se escribe cuando llega más: hasta entonces no se sabe si es el último.
                if (filled == CHUNK) { out.write(cipher.process(Cipher.ENCRYPT_MODE, buffer, CHUNK, last = false)); filled = 0 }
                val n = minOf(CHUNK - filled, end - pos)
                System.arraycopy(b, pos, buffer, filled, n)
                filled += n
                pos += n
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            try {
                out.write(cipher.process(Cipher.ENCRYPT_MODE, buffer, filled, last = true))
                out.flush()
            } finally {
                buffer.fill(0)
                out.close()
            }
        }
    }

    private class DecryptingStream(private val input: InputStream, private val cipher: ChunkCipher) : InputStream() {
        private var plain = ByteArray(0)
        private var pos = 0
        private var done = false
        private val chunk = ByteArray(CHUNK + TAG_BYTES)
        private var lookahead = -1 // primer byte del bloque siguiente, ya leído para saber si este era el último

        override fun read(): Int {
            if (!fill()) return -1
            return plain[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, plain.size - pos)
            System.arraycopy(plain, pos, b, off, n)
            pos += n
            return n
        }

        private fun fill(): Boolean {
            while (pos >= plain.size) {
                if (done) return false
                var n = 0
                if (lookahead >= 0) { chunk[0] = lookahead.toByte(); n = 1 }
                while (n < chunk.size) {
                    val r = input.read(chunk, n, chunk.size - n)
                    if (r < 0) break
                    n += r
                }
                lookahead = if (n == chunk.size) input.read() else -1
                val last = lookahead < 0
                if (n < TAG_BYTES) throw BackupException("Truncated file")
                val wasFirst = cipher.first
                plain = try {
                    cipher.process(Cipher.DECRYPT_MODE, chunk, n, last)
                } catch (e: AEADBadTagException) {
                    // El primer bloque no cuadra: casi seguro la contraseña. Después: archivo cortado o cambiado.
                    // ponytail: un archivo de un solo bloque cortado también dice «contraseña»; no hay forma de distinguirlo.
                    throw if (wasFirst) WrongPasswordException() else BackupException("Damaged or truncated file")
                }
                pos = 0
                done = last
            }
            return true
        }

        override fun close() { plain.fill(0); input.close() }
    }
}
