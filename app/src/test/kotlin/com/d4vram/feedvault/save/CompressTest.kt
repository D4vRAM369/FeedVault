package com.d4vram.feedvault.save

import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CompressTest {
    private val app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = true)))

    @After fun tearDown() = app.container.db.close()

    @Test fun compresses_after_save_only_when_on_supported_and_saved_with_video() {
        assertTrue(Compress.shouldCompressAfterSave(true, true, SaveStatus.OK, true))
        assertTrue(Compress.shouldCompressAfterSave(true, true, SaveStatus.PARTIAL, true))
        assertFalse(Compress.shouldCompressAfterSave(false, true, SaveStatus.OK, true))
        assertFalse(Compress.shouldCompressAfterSave(true, false, SaveStatus.OK, true))
        assertFalse(Compress.shouldCompressAfterSave(true, true, SaveStatus.FAILED, true))
        assertFalse(Compress.shouldCompressAfterSave(true, true, SaveStatus.OK, false))
    }

    @Test fun enqueue_adds_one_link_per_post() {
        val wm = WorkManager.getInstance(app)
        Compress.enqueue(wm, listOf(1, 2, 3))
        assertEquals(3, wm.getWorkInfosForUniqueWork(Compress.WORK_NAME).get().size)
    }

    @Test fun enqueue_nothing_for_empty_list() {
        val wm = WorkManager.getInstance(app)
        Compress.enqueue(wm, emptyList())
        assertEquals(0, wm.getWorkInfosForUniqueWork(Compress.WORK_NAME).get().size)
    }

    @Test fun worker_skips_deleted_post_without_failing_the_chain() = runTest {
        val result = TestListenableWorkerBuilder<CompressWorker>(app)
            .setInputData(workDataOf(Compress.KEY_POST_ID to 999L))
            .build().doWork()
        assertTrue(result is ListenableWorker.Result.Success)
    }
}
