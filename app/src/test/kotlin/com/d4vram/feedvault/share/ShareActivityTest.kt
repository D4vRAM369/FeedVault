package com.d4vram.feedvault.share

import android.content.Intent
import android.os.Looper
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.FakeExtractor
import com.d4vram.feedvault.save.SaveOutcome
import com.d4vram.feedvault.save.testApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ShareActivityTest {
    private val app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))

    @After fun tearDown() = app.container.db.close()

    /**
     * Comparte el texto y espera a que haya resultado (Room trabaja en otro hilo). Solo `create()`: sin
     * ventana no se dibuja la hoja, cuya barra de progreso animada no deja que el looper quede quieto.
     */
    private fun share(text: String): SaveOutcome? {
        val intent = Intent(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val activity = Robolectric.buildActivity(ShareActivity::class.java, intent).create().get()
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            activity.outcome.value?.let { return it }
            Thread.sleep(10)
        }
        return null
    }

    private fun posts() = runBlocking { app.container.postDao.observeAll().first() }

    @Test fun share_with_url_inserts_post_and_enqueues() {
        val outcome = share("Mira https://blog.example.com/p")
        val post = posts().single()
        assertEquals(SaveOutcome.Enqueued(post.id), outcome)
        assertEquals("https://blog.example.com/p", post.canonicalUrl)
    }

    @Test fun share_without_url_reports_no_link_and_inserts_nothing() {
        assertEquals(SaveOutcome.NoUrl, share("solo texto"))
        assertTrue(posts().isEmpty())
    }

    @Test fun share_same_url_twice_reports_already_saved() {
        share("https://twitter.com/a/status/1")
        assertTrue(share("https://x.com/a/status/1") is SaveOutcome.AlreadySaved)
        assertEquals(1, posts().size)
    }
}
