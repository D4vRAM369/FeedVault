package com.d4vram.feedvault.save

import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private lateinit var app: FeedVaultApp
    private val media get() = File(app.filesDir, "media")

    @Before fun setUp() {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))
    }

    @After fun tearDown() = app.container.db.close()

    private suspend fun save(url: String) = (app.container.saveRepository.save(url) as SaveOutcome.Enqueued).postId

    private suspend fun exported(): ByteArray = ByteArrayOutputStream().also { app.container.backup.export(it) }.toByteArray()

    @Test fun export_then_import_restores_posts_and_media() = runTest {
        val kept = save("https://example.com/kept")
        File(media, "$kept/0.jpg").apply { parentFile!!.mkdirs(); writeText("foto") }
        val zip = exported()

        // Después de la copia: un post nuevo y un medio que no estaban.
        val later = save("https://example.com/later")
        File(media, "$later/0.jpg").apply { parentFile!!.mkdirs(); writeText("otra") }

        val prepared = app.container.backup.prepare(ByteArrayInputStream(zip))
        assertEquals(1, prepared.posts)
        app.container.backup.apply(prepared)

        app.container = AppContainer(app, null) // como al reiniciar la app
        val dao = app.container.postDao
        assertNotNull(dao.getById(kept))
        assertNull(dao.getById(later))
        assertEquals("foto", File(media, "$kept/0.jpg").readText())
        assertFalse(File(media, "$later").exists())
        assertFalse(prepared.dir.exists())
    }

    @Test fun export_reports_progress_up_to_the_total() = runTest {
        // La notificación de la copia muestra este progreso: debe crecer y acabar justo en el total (base de datos + medios).
        val id = save("https://example.com/progress")
        File(media, "$id/0.jpg").apply { parentFile!!.mkdirs(); writeText("foto") }
        val reports = mutableListOf<Pair<Long, Long>>()
        app.container.backup.export(ByteArrayOutputStream()) { done, total -> reports += done to total }
        val total = reports.last().second
        assertTrue(total > 4)                                    // al menos la base de datos y los 4 bytes de la foto
        assertEquals(total, reports.last().first)                // termina al 100 %
        assertEquals(reports.map { it.first }.sorted(), reports.map { it.first }) // nunca retrocede
        assertEquals(0, BackupNotice.percent(0, 0))              // sin nada que copiar, sin dividir entre cero
        assertEquals(43, BackupNotice.percent(43, 100))
    }

    @Test fun export_includes_changes_still_in_the_wal() = runTest {
        save("https://example.com/a")
        val prepared = app.container.backup.prepare(ByteArrayInputStream(exported()))
        assertEquals(1, prepared.posts)
    }

    @Test fun encrypted_roundTrip() = runTest {
        VaultCrypto.argonMemoryKiB = 1024; VaultCrypto.argonIterations = 1
        val kept = save("https://example.com/kept")
        File(media, "$kept/0.jpg").apply { parentFile!!.mkdirs(); writeText("foto") }
        val enc = ByteArrayOutputStream().also { app.container.backup.exportEncrypted(it, "secreta".toCharArray()) }.toByteArray()
        assertTrue(VaultCrypto.isEncrypted(enc))
        val prepared = app.container.backup.prepareEncrypted(ByteArrayInputStream(enc), "secreta".toCharArray())
        assertEquals(1, prepared.posts)
        assertEquals("foto", File(prepared.dir, "media/$kept/0.jpg").readText())
        prepared.dir.deleteRecursively()
    }

    @Test fun encrypted_wrongPassword_leavesNoTempFiles() = runTest {
        VaultCrypto.argonMemoryKiB = 1024; VaultCrypto.argonIterations = 1
        save("https://example.com/a")
        val enc = ByteArrayOutputStream().also { app.container.backup.exportEncrypted(it, "secreta".toCharArray()) }.toByteArray()
        assertThrows(WrongPasswordException::class.java) {
            kotlinx.coroutines.runBlocking { app.container.backup.prepareEncrypted(ByteArrayInputStream(enc), "otra".toCharArray()) }
        }
        assertFalse(File(app.cacheDir, "import").exists())
    }

    private fun zipOf(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }.toByteArray()

    private fun rejects(bytes: ByteArray) = runTest {
        val id = save("https://example.com/mine")
        assertThrows(BackupException::class.java) { kotlinx.coroutines.runBlocking { app.container.backup.prepare(ByteArrayInputStream(bytes)) } }
        assertNotNull(app.container.postDao.getById(id)) // el archivo actual sigue igual
    }

    @Test fun other_zip_is_rejected() = rejects(zipOf("manifest.json" to """{"app":"Otra","format":1,"schemaVersion":1}"""))

    @Test fun zip_without_manifest_is_rejected() = rejects(zipOf("hola.txt" to "x"))

    @Test fun newer_schema_is_rejected() = rejects(zipOf("manifest.json" to """{"app":"FeedVault","format":1,"schemaVersion":999}"""))

    @Test fun zip_slip_entry_is_rejected() = rejects(zipOf("../../evil.txt" to "x"))

    @Test fun damaged_database_is_rejected() = rejects(zipOf("manifest.json" to """{"app":"FeedVault","format":1,"schemaVersion":1}""", "feedvault.db" to "no soy sqlite"))
}
