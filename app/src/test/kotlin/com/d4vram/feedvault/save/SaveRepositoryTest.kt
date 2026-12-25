package com.d4vram.feedvault.save

import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SaveRepositoryTest {
    private val app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))
    private val container = app.container

    @After fun tearDown() = container.db.close()

    @Test fun text_without_url_returns_NoUrl_and_inserts_nothing() = runTest {
        assertEquals(SaveOutcome.NoUrl, container.saveRepository.save("solo texto"))
        assertTrue(container.postDao.observeAll().first().isEmpty())
    }

    @Test fun new_url_inserts_pending_and_enqueues_unique_work() = runTest {
        val outcome = container.saveRepository.save("Mira https://x.com/a/status/1?s=20")
        val id = (outcome as SaveOutcome.Enqueued).postId
        val post = container.postDao.getById(id)!!
        assertEquals(SaveStatus.PENDING, post.status)
        assertEquals("https://x.com/a/status/1", post.canonicalUrl)
        assertEquals(Network.X, post.network)
        val work = container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
    }

    @Test fun same_post_shared_twice_returns_AlreadySaved() = runTest {
        val first = container.saveRepository.save("https://twitter.com/a/status/1") as SaveOutcome.Enqueued
        assertEquals(SaveOutcome.AlreadySaved(first.postId), container.saveRepository.save("https://x.com/a/status/1"))
    }

    @Test fun original_url_is_kept_as_shared() = runTest {
        val id = (container.saveRepository.save("Mira https://www.threads.net/@a/post/XYZ?xmt=1") as SaveOutcome.Enqueued).postId
        val post = container.postDao.getById(id)!!
        assertEquals("https://www.threads.net/@a/post/XYZ?xmt=1", post.originalUrl)
        assertEquals("https://threads.com/@a/post/XYZ", post.canonicalUrl)
    }

    @Test fun quora_original_url_drops_who_shared_it() = runTest {
        // En Quora los parámetros del compartido (srid, share) identifican a quien lo pasó: «Compartir» y «Ver original» no los reenvían.
        val id = (container.saveRepository.save("https://es.quora.com/profile/Autora/Mi-gato-Robin?share=7723ed7f&srid=h7bNF8") as SaveOutcome.Enqueued).postId
        val post = container.postDao.getById(id)!!
        assertEquals("https://es.quora.com/profile/Autora/Mi-gato-Robin", post.originalUrl)
        assertEquals("https://es.quora.com/profile/Autora/Mi-gato-Robin", post.canonicalUrl)
    }

    @Test fun sharing_orphan_pending_post_again_enqueues_it() = runTest {
        // Post PENDING sin trabajo (p. ej. el proceso murió entre insertar y encolar).
        val id = container.postDao.insertOrGetId(
            com.d4vram.feedvault.data.Post(canonicalUrl = "https://a.com/1", originalUrl = "https://a.com/1", network = Network.WEB, title = null, text = null,
                authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = 1, status = SaveStatus.PENDING, failureReason = null, categoryId = null),
        )
        assertEquals(SaveOutcome.AlreadySaved(id), container.saveRepository.save("https://a.com/1"))
        assertEquals(WorkInfo.State.ENQUEUED, container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single().state)
    }

    @Test fun sharing_failed_post_again_retries_it() = runTest {
        val id = (container.saveRepository.save("https://a.com/1") as SaveOutcome.Enqueued).postId
        container.postDao.update(container.postDao.getById(id)!!.copy(status = SaveStatus.FAILED, failureReason = "HTTP 404"))
        assertEquals(SaveOutcome.AlreadySaved(id), container.saveRepository.save("https://a.com/1"))
        assertEquals(SaveStatus.PENDING, container.postDao.getById(id)!!.status)
    }

    @Test fun retry_sets_pending_and_reenqueues() = runTest {
        val id = (container.saveRepository.save("https://a.com/1") as SaveOutcome.Enqueued).postId
        container.postDao.update(container.postDao.getById(id)!!.copy(status = SaveStatus.FAILED, failureReason = "HTTP 404"))
        container.saveRepository.retry(id)
        assertEquals(SaveStatus.PENDING, container.postDao.getById(id)!!.status)
        assertEquals(WorkInfo.State.ENQUEUED, container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single().state)
    }

    private fun sharedVideo(bytes: String = "vídeo de prueba") =
        SharedFile(java.io.File(container.sharedFilesDir, "t/${System.nanoTime()}.mp4").apply { parentFile!!.mkdirs(); writeText(bytes) }, com.d4vram.feedvault.data.MediaType.VIDEO)

    @Test fun shared_file_without_link_is_a_complete_local_post() = runTest {
        val id = (container.saveRepository.saveFiles("", listOf(sharedVideo())) as SaveOutcome.Enqueued).postId
        val post = container.postDao.getById(id)!!
        assertEquals(Network.LOCAL, post.network)
        assertEquals(SaveStatus.OK, post.status)
        assertTrue(post.canonicalUrl.startsWith("local:"))
        val media = container.postDao.mediaFor(id).single()
        assertTrue(container.mediaDownloader.file(media.localPath!!).readText() == "vídeo de prueba")
    }

    @Test fun same_file_shared_twice_is_not_duplicated() = runTest {
        val first = container.saveRepository.saveFiles("", listOf(sharedVideo("igual"))) as SaveOutcome.Enqueued
        assertEquals(SaveOutcome.AlreadySaved(first.postId), container.saveRepository.saveFiles("", listOf(sharedVideo("igual"))))
    }

    @Test fun sharing_a_trashed_link_or_local_file_restores_the_original() = runTest {
        val url = "https://example.com/1"
        val link = (container.saveRepository.save(url) as SaveOutcome.Enqueued).postId
        container.postDao.setStatus(link, SaveStatus.OK, null)
        val local = (container.saveRepository.saveFiles("", listOf(sharedVideo())) as SaveOutcome.Enqueued).postId
        container.vaultRepository.trash(link)
        container.vaultRepository.trash(local)
        assertEquals(SaveOutcome.AlreadySaved(link), container.saveRepository.save(url))
        assertEquals(SaveOutcome.AlreadySaved(local), container.saveRepository.saveFiles("", listOf(sharedVideo())))
        assertEquals(2, container.postDao.observeCount().first())
        assertTrue(container.postDao.observeTrash().first().isEmpty())
    }

    private val postUrl = "https://www.reddit.com/r/a/comments/abc/titulo/"
    private fun resolving(target: String?) = SaveRepository(container.postDao, container.workManager, resolveShortLink = { target })

    /** Reddit da un enlace /s/ distinto cada vez: el post a medias se reconoce al compartir y no se crea otro. */
    @Test fun new_short_link_of_a_partial_post_returns_that_post() = runTest {
        val id = (container.saveRepository.save(postUrl) as SaveOutcome.Enqueued).postId
        container.postDao.setStatus(id, SaveStatus.PARTIAL, null)
        assertEquals(SaveOutcome.AlreadySaved(id), resolving(postUrl).save("https://www.reddit.com/r/a/s/CODE2"))
        assertEquals(1, container.postDao.observeCount().first())
    }

    @Test fun new_short_link_of_a_trashed_post_restores_it() = runTest {
        val id = (container.saveRepository.save(postUrl) as SaveOutcome.Enqueued).postId
        container.postDao.setStatus(id, SaveStatus.OK, null)
        container.vaultRepository.trash(id)
        assertEquals(SaveOutcome.AlreadySaved(id), resolving(postUrl).save("https://www.reddit.com/r/a/s/CODE2"))
        assertNull(container.postDao.getById(id)!!.trashedAt)
    }

    @Test fun short_link_of_a_new_post_is_saved_with_its_real_url() = runTest {
        val shared = "https://www.reddit.com/r/a/s/CODE1"
        val post = container.postDao.getById((resolving(postUrl).save(shared) as SaveOutcome.Enqueued).postId)!!
        assertEquals(UrlNormalizer.canonicalize(postUrl), post.canonicalUrl)
        assertEquals(shared, post.originalUrl)
    }

    @Test fun short_link_that_cannot_be_resolved_is_saved_as_is() = runTest {
        val post = container.postDao.getById((resolving(null).save("https://www.reddit.com/r/a/s/CODE1") as SaveOutcome.Enqueued).postId)!!
        assertEquals("https://reddit.com/r/a/s/CODE1", post.canonicalUrl)
    }

    @Test fun shared_file_with_link_completes_a_partial_post() = runTest {
        val story = "https://www.instagram.com/stories/instagram/3456789012345678901/"
        val id = (container.saveRepository.save(story) as SaveOutcome.Enqueued).postId
        container.postDao.setStatus(id, SaveStatus.PARTIAL, "login required")
        assertEquals(SaveOutcome.Enqueued(id), container.saveRepository.saveFiles(story, listOf(sharedVideo())))
        val post = container.postDao.getById(id)!!
        assertEquals(SaveStatus.OK, post.status)
        assertEquals(Network.INSTAGRAM, post.network)
        assertEquals(1, container.postDao.mediaFor(id).size)
    }

    private suspend fun pendingPost(url: String, savedAt: Long) = container.postDao.insertOrGetId(
        com.d4vram.feedvault.data.Post(canonicalUrl = url, originalUrl = url, network = Network.WEB, title = null, text = null,
            authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = savedAt, status = SaveStatus.PENDING, failureReason = null, categoryId = null),
    )

    @Test fun pause_cancels_the_work_and_leaves_the_post_retryable() = runTest {
        val id = (container.saveRepository.save("https://a.com/p") as SaveOutcome.Enqueued).postId
        container.saveRepository.pause(id)
        assertEquals(SaveStatus.FAILED, container.postDao.getById(id)!!.status)
        assertEquals(REASON_PAUSED, container.postDao.getById(id)!!.failureReason)
        assertEquals(WorkInfo.State.CANCELLED, container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single().state)
        container.saveRepository.retry(id)
        assertEquals(SaveStatus.PENDING, container.postDao.getById(id)!!.status)
        assertEquals(WorkInfo.State.ENQUEUED, container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single().state)
    }

    @Test fun stuck_pending_without_work_becomes_interrupted_but_live_or_new_ones_stay() = runTest {
        val stuck = pendingPost("https://a.com/stuck", savedAt = 1)
        val alive = pendingPost("https://a.com/alive", savedAt = 2)
        ExtractWorker.enqueue(container.workManager, alive, androidx.work.ExistingWorkPolicy.KEEP)
        val fresh = pendingPost("https://a.com/fresh", savedAt = 5_000)
        container.saveRepository.recoverStuck(startedAt = 4_000)
        assertEquals(SaveStatus.FAILED, container.postDao.getById(stuck)!!.status)
        assertEquals(REASON_INTERRUPTED, container.postDao.getById(stuck)!!.failureReason)
        assertEquals(SaveStatus.PENDING, container.postDao.getById(fresh)!!.status)
        // «alive» es igual de viejo pero tiene trabajo encolado: no se toca.
        assertEquals(SaveStatus.PENDING, container.postDao.getById(alive)!!.status)
    }

    @Test fun startup_clears_error_page_titles_and_texts_saved_before() = runTest {
        val id = pendingPost("https://quora.com/q", savedAt = 1)
        container.postDao.applyExtraction(id, "Just a moment...", "Enable JavaScript and cookies to continue", null, null, null, SaveStatus.PARTIAL)
        val good = pendingPost("https://a.com/good", savedAt = 1)
        container.postDao.applyExtraction(good, "Just a moment of calm", "texto", null, null, null, SaveStatus.OK)
        container.saveRepository.recoverStuck(startedAt = 4_000)
        assertNull(container.postDao.getById(id)!!.title)
        assertNull(container.postDao.getById(id)!!.text)
        assertEquals("Just a moment of calm", container.postDao.getById(good)!!.title)
    }
}
