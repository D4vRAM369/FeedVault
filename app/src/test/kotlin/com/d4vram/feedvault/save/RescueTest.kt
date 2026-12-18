package com.d4vram.feedvault.save

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.d4vram.feedvault.data.FeedVaultDatabase
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RescueTest {
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao
    private var now = 10 * Rescue.INTERVAL_MS
    private var verdict = Verdict.GONE
    private var asked = 0
    private var onOpen = true
    private lateinit var rescue: Rescue

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java).allowMainThreadQueries().build()
        dao = db.postDao()
        rescue = Rescue(dao, check = { asked++; verdict }, onOpen = { onOpen }, now = { now })
    }
    @After fun tearDown() = db.close()

    private suspend fun save(url: String = "https://x.com/a/status/1", network: Network = Network.X, status: SaveStatus = SaveStatus.OK) =
        dao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = url, network = network, title = null, text = null, authorName = null,
                authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = 1, status = status,
                failureReason = null, categoryId = null,
            ),
        )

    @Test fun gone_keeps_the_first_date_and_alive_clears_it() = runTest {
        val id = save()
        assertEquals(Verdict.GONE, rescue.checkOnOpen(id))
        assertEquals(now, dao.getById(id)!!.goneAt)
        val first = now
        now += Rescue.INTERVAL_MS + 1
        rescue.checkOnOpen(id)
        assertEquals(first, dao.getById(id)!!.goneAt) // sigue siendo la primera vez que se vio caído
        assertEquals(now, dao.getById(id)!!.checkedAt)
        now += Rescue.INTERVAL_MS + 1
        verdict = Verdict.ALIVE
        rescue.checkOnOpen(id)
        assertNull(dao.getById(id)!!.goneAt) // la cuenta volvió: fuera el sello
    }

    @Test fun unknown_preserves_the_seal_and_limits_retries() = runTest {
        val id = save()
        dao.setOriginalState(id, goneAt = 1, checkedAt = now - Rescue.INTERVAL_MS)
        verdict = Verdict.UNKNOWN
        assertEquals(Verdict.UNKNOWN, rescue.checkOnOpen(id))
        assertEquals(1L, dao.getById(id)!!.goneAt)
        assertEquals(now, dao.getById(id)!!.checkedAt)
        assertNull(rescue.checkOnOpen(id))
        rescue.weekly(pauseMs = 0)
        assertEquals(1, asked)
        now += Rescue.INTERVAL_MS
        assertEquals(Verdict.UNKNOWN, rescue.checkOnOpen(id))
    }

    @Test fun weekly_and_open_share_the_same_reservation() = runTest {
        val id = save()
        val weekly = Rescue(dao, check = {
            assertNull(rescue.checkOnOpen(id))
            Verdict.ALIVE
        }, onOpen = { true }, now = { now })
        weekly.weekly(pauseMs = 0)
        assertEquals(0, asked)
    }

    @Test fun recent_check_is_not_repeated() = runTest {
        val id = save()
        rescue.checkOnOpen(id)
        now += Rescue.INTERVAL_MS / 2
        assertNull(rescue.checkOnOpen(id))
        assertEquals(1, asked)
    }

    @Test fun off_trashed_pending_or_unsupported_are_not_checked() = runTest {
        val reddit = save("https://reddit.com/r/a/comments/x/", Network.REDDIT)
        val pending = save("https://x.com/a/status/2", status = SaveStatus.PENDING)
        val trashed = save("https://x.com/a/status/3").also { dao.trash(it, 5) }
        assertNull(rescue.checkOnOpen(reddit))
        assertNull(rescue.checkOnOpen(pending))
        assertNull(rescue.checkOnOpen(trashed))
        onOpen = false
        assertNull(rescue.checkOnOpen(save("https://x.com/a/status/4")))
        assertEquals(0, asked)
    }

    @Test fun weekly_checks_due_posts_up_to_the_limit_and_counts_new_gone() = runTest {
        val a = save("https://x.com/a/status/10")
        val b = save("https://x.com/a/status/11")
        save("https://x.com/a/status/12")
        save("https://reddit.com/r/a/comments/y/", Network.REDDIT) // no se comprueba
        dao.setOriginalState(b, goneAt = 1, checkedAt = 1) // ya rescatado antes: no cuenta como nuevo
        onOpen = false // el repaso semanal no depende de «al abrir»
        assertEquals(2, rescue.weekly(pauseMs = 0, limit = 3)) // a y c, nuevos; b ya lo estaba
        assertEquals(3, asked) // Reddit, ni preguntado
        assertEquals(now, dao.getById(a)!!.goneAt)
        assertEquals(1L, dao.getById(b)!!.goneAt)
        now += 1
        assertEquals(0, rescue.weekly(pauseMs = 0, limit = 3)) // recién comprobados: nada que hacer
        assertEquals(3, asked)
    }
}
