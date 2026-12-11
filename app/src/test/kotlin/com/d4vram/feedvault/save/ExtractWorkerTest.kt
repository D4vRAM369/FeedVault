package com.d4vram.feedvault.save

import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExtractWorkerTest {
    private val server = MockWebServer().apply { start() }
    private lateinit var app: com.d4vram.feedvault.FeedVaultApp

    @After fun tearDown() {
        app.container.db.close()
        server.shutdown()
    }

    /** Guarda una URL de x.com (sin encolar trabajo real) y ejecuta el worker con el intento indicado. */
    private suspend fun run(specificFails: Boolean, genericFails: Boolean = false, attempt: Int = 0, media: List<ExtractedMedia> = emptyList(), onExtract: suspend (String) -> Unit = {}): Pair<Long, ListenableWorker.Result> {
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.X, specificFails, media, onExtract = onExtract)), FakeExtractor(Network.WEB, genericFails)))
        val id = (app.container.saveRepository.save("https://x.com/a/status/1") as SaveOutcome.Enqueued).postId
        return id to work(id, attempt)
    }

    private suspend fun work(id: Long, attempt: Int = 0) = TestListenableWorkerBuilder<ExtractWorker>(app)
        .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id))
        .setRunAttemptCount(attempt)
        .build()
        .doWork()

    @Test fun successful_extraction_sets_ok_and_stores_media() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(10))))
        val (id, result) = run(specificFails = false, media = listOf(ExtractedMedia(MediaType.IMAGE, server.url("/i").toString())))
        assertEquals(ListenableWorker.Result.success(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertEquals("Texto del post", post.text)
        assertEquals("@autora", post.authorHandle)
        val media = app.container.postDao.mediaFor(id).single()
        assertTrue(app.container.mediaDownloader.file(media.localPath!!).exists())
    }

    @Test fun specific_extractor_sets_network_unknown_from_the_url() = runTest {
        // Mastodon no tiene dominio fijo: se guarda como WEB y su extractor lo corrige.
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.MASTODON, fails = false)), FakeExtractor(Network.WEB, fails = false)))
        val id = (app.container.saveRepository.save("https://mastodon.social/@a/1") as SaveOutcome.Enqueued).postId
        assertEquals(Network.WEB, app.container.postDao.getById(id)!!.network)
        work(id)
        assertEquals(Network.MASTODON, app.container.postDao.getById(id)!!.network)
    }

    @Test fun capture_finished_during_extraction_is_not_overwritten() = runTest {
        // La captura asistida de Reddit deja el post OK mientras el worker extrae: el worker no lo pisa.
        val (id, result) = run(specificFails = false, onExtract = {
            val dao = app.container.postDao
            dao.setStatus(dao.findByUrl("https://x.com/a/status/1")!!.id, SaveStatus.OK, null)
        })
        assertEquals(ListenableWorker.Result.success(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertEquals(null, post.text)
    }

    @Test fun fallback_sets_partial() = runTest {
        val (id, result) = run(specificFails = true)
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(SaveStatus.PARTIAL, app.container.postDao.getById(id)!!.status)
    }

    @Test fun broken_media_sets_partial() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        val (id, _) = run(specificFails = false, media = listOf(ExtractedMedia(MediaType.IMAGE, server.url("/roto").toString())))
        assertEquals(SaveStatus.PARTIAL, app.container.postDao.getById(id)!!.status)
    }

    @Test fun failure_on_last_attempt_sets_failed_and_keeps_url() = runTest {
        val (id, result) = run(specificFails = true, genericFails = true, attempt = 2)
        assertEquals(ListenableWorker.Result.success(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.FAILED, post.status)
        assertEquals("https://x.com/a/status/1", post.canonicalUrl)
        assertEquals("X no responde · WEB no responde", post.failureReason) // el motivo de la red, delante
    }

    @Test fun failure_on_first_attempt_returns_retry_and_stays_pending() = runTest {
        val (id, result) = run(specificFails = true, genericFails = true, attempt = 0)
        assertEquals(ListenableWorker.Result.retry(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.PENDING, post.status)
        assertNull(post.failureReason)
    }

    @Test fun error_in_extraction_sets_failed_with_reason_instead_of_staying_pending() = runTest {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false, onExtract = { throw StackOverflowError("boom") })))
        val id = (app.container.saveRepository.save("https://www.example.com/p") as SaveOutcome.Enqueued).postId
        assertEquals(ListenableWorker.Result.success(), work(id))
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.FAILED, post.status)
        assertEquals("StackOverflowError: boom", post.failureReason)
    }

    @Test fun worker_fetches_the_url_as_shared() = runTest {
        var fetched: String? = null
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false, onExtract = { fetched = it })))
        val id = (app.container.saveRepository.save("https://www.example.com/p/?ref=x") as SaveOutcome.Enqueued).postId
        work(id)
        assertEquals("https://www.example.com/p/?ref=x", fetched)
    }

    @Test fun organization_changes_during_extraction_are_kept() = runTest {
        val (id, _) = run(specificFails = false, onExtract = {
            val dao = app.container.postDao
            dao.update(dao.findByUrl("https://x.com/a/status/1")!!.copy(favorite = true, note = "mi nota"))
        })
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertTrue(post.favorite)
        assertEquals("mi nota", post.note)
    }

    @Test fun retry_does_not_erase_previous_copy() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(10))))
        val media = listOf(ExtractedMedia(MediaType.IMAGE, server.url("/i").toString()))
        val (id, _) = run(specificFails = false, media = media)
        val firstPath = app.container.postDao.mediaFor(id).single().localPath!!
        // Segundo intento: el original ya no da texto y la imagen da 404.
        app.container = com.d4vram.feedvault.AppContainer(app, ExtractorRegistry(listOf(FakeExtractor(Network.X, false, media, text = null)), FakeExtractor(Network.WEB, false)))
        server.enqueue(MockResponse().setResponseCode(404))
        work(id)
        val post = app.container.postDao.getById(id)!!
        assertEquals("Texto del post", post.text)
        assertEquals(firstPath, app.container.postDao.mediaFor(id).single().localPath)
        assertTrue(app.container.mediaDownloader.file(firstPath).exists())
    }

    /** App cuyo único extractor es un genérico sin texto ni medios (muro de login) que acaba en [resolvedUrl]. */
    private fun genericApp(text: String? = null, resolvedUrl: String? = null) {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false, text = text, resolvedUrl = resolvedUrl)))
    }

    private suspend fun saveAndWork(url: String): Long {
        val id = (app.container.saveRepository.save(url) as SaveOutcome.Enqueued).postId
        work(id)
        return id
    }

    @Test fun nothing_extracted_sets_partial() = runTest {
        genericApp()
        val id = saveAndWork("https://www.instagram.com/p/ABC/")
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.PARTIAL, post.status)
        assertEquals(REASON_EMPTY_PAGE, post.failureReason)
        assertEquals(1, post.deadFails)
        work(id)
        assertEquals(2, app.container.postDao.getById(id)!!.deadFails) // seguidos: suma
    }

    @Test fun short_link_adopts_resolved_url() = runTest {
        genericApp(text = "t", resolvedUrl = "https://www.reddit.com/r/a/comments/1/titulo/?share_id=x&utm_source=share")
        val id = saveAndWork("https://www.reddit.com/r/a/s/CODE1")
        assertEquals("https://reddit.com/r/a/comments/1", app.container.postDao.getById(id)!!.canonicalUrl)
    }

    @Test fun redirect_with_double_encoded_slug_stores_clean_url() = runTest {
        // Caso real: el enlace corto redirige a una URL con el título codificado dos veces (%25C3).
        genericApp(text = "t", resolvedUrl = "https://www.reddit.com/r/a/comments/1/el_que_campa%25C3%25B1a/?share_id=x")
        val id = saveAndWork("https://www.reddit.com/r/a/s/CODE1")
        val url = app.container.postDao.getById(id)!!.canonicalUrl
        assertEquals("https://reddit.com/r/a/comments/1", url)
        assertTrue(!url.contains('%'))
    }

    @Test fun second_short_link_to_same_post_is_merged() = runTest {
        genericApp(text = "t", resolvedUrl = "https://www.reddit.com/r/a/comments/1/titulo/")
        val first = saveAndWork("https://www.reddit.com/r/a/s/CODE1")
        val second = saveAndWork("https://www.reddit.com/r/a/s/CODE2")
        assertNull(app.container.postDao.getById(second))
        assertEquals(first, app.container.postDao.findByUrl("https://reddit.com/r/a/comments/1")!!.id)
    }

    @Test fun redirect_of_normal_url_is_ignored() = runTest {
        // Un post de Instagram que redirige al login no puede adoptar esa URL: todos se fusionarían en uno.
        genericApp(resolvedUrl = "https://www.instagram.com/accounts/login/")
        val id = saveAndWork("https://www.instagram.com/p/ABC/")
        assertEquals("https://instagram.com/p/ABC", app.container.postDao.getById(id)!!.canonicalUrl)
    }

    @Test fun incomplete_extraction_sets_partial() = runTest {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false, complete = false)))
        val id = saveAndWork("https://example.com/p")
        assertEquals(SaveStatus.PARTIAL, app.container.postDao.getById(id)!!.status)
    }

    @Test fun specific_extractor_title_only_is_ok() = runTest {
        // Post de Reddit que enlaza a un artículo: el título es el contenido. Con el genérico no (título «Instagram» = muro).
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.REDDIT, fails = false, text = null)), FakeExtractor(Network.WEB, fails = false)))
        val id = saveAndWork("https://www.reddit.com/r/a/comments/abc/t")
        assertEquals(SaveStatus.OK, app.container.postDao.getById(id)!!.status)
    }

    @Test fun fallback_reason_is_recorded() = runTest {
        // Si el extractor de la red falla y responde el genérico, queda dicho por qué (p. ej. «HTTP 403»).
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.REDDIT, fails = true)), FakeExtractor(Network.WEB, fails = false)))
        val id = saveAndWork("https://www.reddit.com/r/a/comments/abc/t")
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.PARTIAL, post.status)
        assertEquals("REDDIT no responde", post.failureReason)
    }

    /** Mismo archivo, otros extractores: para simular que la red responde distinto al regenerar. */
    private fun swap(registry: ExtractorRegistry) {
        app.container.db.close()
        app.container = com.d4vram.feedvault.AppContainer(app, registry)
    }

    private suspend fun forced(id: Long, attempt: Int = 0) = TestListenableWorkerBuilder<ExtractWorker>(app)
        .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id, ExtractWorker.KEY_FORCE to true, BulkRegenerate.KEY_INDEX to 1, BulkRegenerate.KEY_TOTAL to 1))
        .setRunAttemptCount(attempt)
        .build()
        .doWork()

    @Test fun forced_regenerate_re_extracts_an_ok_post() = runTest {
        val (id, _) = run(specificFails = false)
        app.container.postDao.setText(id, "viejo")
        forced(id)
        assertEquals("Texto del post", app.container.postDao.getById(id)!!.text)
    }

    @Test fun forced_regenerate_keeps_an_ok_post_when_only_the_generic_answers() = runTest {
        val (id, _) = run(specificFails = false)
        app.container.postDao.setText(id, "bueno")
        swap(ExtractorRegistry(listOf(FakeExtractor(Network.X, fails = true)), FakeExtractor(Network.WEB, fails = false)))
        forced(id)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertEquals("bueno", post.text)
    }

    @Test fun forced_regenerate_that_fails_leaves_the_post_as_it_was() = runTest {
        val (id, _) = run(specificFails = false)
        swap(ExtractorRegistry(listOf(FakeExtractor(Network.X, fails = true)), FakeExtractor(Network.WEB, fails = true)))
        assertEquals(ListenableWorker.Result.success(), forced(id, attempt = 2))
        assertEquals(SaveStatus.OK, app.container.postDao.getById(id)!!.status)
    }

    private suspend fun regen(id: Long) = TestListenableWorkerBuilder<ExtractWorker>(app)
        .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id, ExtractWorker.KEY_REGENERATE to true))
        .build()
        .doWork()

    @Test fun regenerate_updates_text_keeps_saved_media_and_reports_it() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(10))))
        val media = listOf(ExtractedMedia(MediaType.IMAGE, server.url("/i").toString()))
        val (id, _) = run(specificFails = false, media = media)
        val path = app.container.postDao.mediaFor(id).single().localPath!!
        app.container.postDao.setText(id, "sin formato")
        val result = regen(id) as ListenableWorker.Result.Success
        assertEquals("Texto del post", app.container.postDao.getById(id)!!.text)
        assertEquals(path, app.container.postDao.mediaFor(id).single().localPath)
        assertEquals(1, server.requestCount) // la imagen no se volvió a bajar
        assertEquals(RegenReport(textChanged = true, kept = 1), RegenReport.from(result.outputData))
    }

    @Test fun regenerate_keeps_the_full_x_text_and_heals_the_cut() = runTest {
        // Tuit largo ya completado por la captura; el CDN vuelve a dar el recorte (incompleto).
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.X, false, text = "Hola\n\n~ Uno", complete = false)), FakeExtractor(Network.WEB, false)))
        val id = (app.container.saveRepository.save("https://x.com/a/status/1") as SaveOutcome.Enqueued).postId
        work(id)
        app.container.postDao.setText(id, "Hola\n\n~ Uno\n~ Dos")
        val report = RegenReport.from((regen(id) as ListenableWorker.Result.Success).outputData)!!
        val post = app.container.postDao.getById(id)!!
        assertEquals("Hola\n\n~ Uno\n~ Dos", post.text)
        assertEquals(SaveStatus.OK, post.status)
        assertTrue(report.keptLongerText)
    }

    @Test fun regenerate_that_fails_reports_why_and_keeps_the_post() = runTest {
        val (id, _) = run(specificFails = false)
        swap(ExtractorRegistry(listOf(FakeExtractor(Network.X, fails = true)), FakeExtractor(Network.WEB, fails = true)))
        val result = TestListenableWorkerBuilder<ExtractWorker>(app)
            .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id, ExtractWorker.KEY_REGENERATE to true))
            .setRunAttemptCount(2).build().doWork() as ListenableWorker.Result.Success
        assertTrue(RegenReport.from(result.outputData)!!.error != null)
        assertEquals(SaveStatus.OK, app.container.postDao.getById(id)!!.status)
    }

    @Test fun missing_post_succeeds_so_a_bulk_chain_goes_on() = runTest {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))
        assertEquals(ListenableWorker.Result.success(), forced(999))
    }

    @Test fun quora_from_the_generic_is_only_a_preview_and_stays_partial() = runTest {
        app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))
        val id = (app.container.saveRepository.save("https://es.quora.com/Pregunta/answer/Autora") as SaveOutcome.Enqueued).postId
        assertEquals(Network.QUORA, app.container.postDao.getById(id)!!.network)
        work(id)
        assertEquals(SaveStatus.PARTIAL, app.container.postDao.getById(id)!!.status)
    }
}
