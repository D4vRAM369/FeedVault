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
    private suspend fun run(specificFails: Boolean, genericFails: Boolean = false, attempt: Int = 0, media: List<ExtractedMedia> = emptyList()): Pair<Long, ListenableWorker.Result> {
        app = testApp(ExtractorRegistry(listOf(FakeExtractor(Network.X, specificFails, media)), FakeExtractor(Network.WEB, genericFails)))
        val id = (app.container.saveRepository.save("https://x.com/a/status/1") as SaveOutcome.Enqueued).postId
        val worker = TestListenableWorkerBuilder<ExtractWorker>(app)
            .setInputData(workDataOf(ExtractWorker.KEY_POST_ID to id))
            .setRunAttemptCount(attempt)
            .build()
        return id to worker.doWork()
    }

    @Test fun successful_extraction_sets_ok_and_stores_media() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(10))))
        val (id, result) = run(specificFails = false, media = listOf(ExtractedMedia(MediaType.IMAGE, server.url("/i").toString())))
        assertEquals(ListenableWorker.Result.success(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertEquals("Texto del post", post.text)
        assertEquals("@autora", post.authorHandle)
        val media = app.container.postDao.mediaFor(id).single()
        assertTrue(File(media.localPath!!).exists())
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
        assertEquals("WEB no responde", post.failureReason)
    }

    @Test fun failure_on_first_attempt_returns_retry_and_stays_pending() = runTest {
        val (id, result) = run(specificFails = true, genericFails = true, attempt = 0)
        assertEquals(ListenableWorker.Result.retry(), result)
        val post = app.container.postDao.getById(id)!!
        assertEquals(SaveStatus.PENDING, post.status)
        assertNull(post.failureReason)
    }
}
