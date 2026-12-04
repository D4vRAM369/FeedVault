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

    @Test fun retry_sets_pending_and_reenqueues() = runTest {
        val id = (container.saveRepository.save("https://a.com/1") as SaveOutcome.Enqueued).postId
        container.postDao.update(container.postDao.getById(id)!!.copy(status = SaveStatus.FAILED, failureReason = "HTTP 404"))
        container.saveRepository.retry(id)
        assertEquals(SaveStatus.PENDING, container.postDao.getById(id)!!.status)
        assertEquals(WorkInfo.State.ENQUEUED, container.workManager.getWorkInfosForUniqueWork("extract-$id").get().single().state)
    }
}
