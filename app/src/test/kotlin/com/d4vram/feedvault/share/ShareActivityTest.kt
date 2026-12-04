package com.d4vram.feedvault.share

import android.content.Intent
import android.os.Looper
import com.d4vram.feedvault.data.SaveStatus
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

    @Test fun second_share_while_sheet_is_open_is_saved_too() {
        val first = Intent(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://a.example.com/1")
        val controller = Robolectric.buildActivity(ShareActivity::class.java, first).create()
        controller.newIntent(Intent(first).putExtra(Intent.EXTRA_TEXT, "https://b.example.com/2"))
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (posts().size == 2) return
            Thread.sleep(10)
        }
        assertEquals(setOf("https://a.example.com/1", "https://b.example.com/2"), posts().map { it.canonicalUrl }.toSet())
    }

    @Test fun second_share_is_saved_even_if_the_sheet_closes_right_away() {
        // Dos enlaces en menos de un segundo y la hoja se cierra enseguida (p. ej. abre la captura de Reddit).
        val first = Intent(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://a.example.com/1")
        val controller = Robolectric.buildActivity(ShareActivity::class.java, first).create()
        controller.newIntent(Intent(first).putExtra(Intent.EXTRA_TEXT, "https://b.example.com/2"))
        controller.pause().stop().destroy()
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (posts().size == 2) return
            Thread.sleep(10)
        }
        assertEquals(setOf("https://a.example.com/1", "https://b.example.com/2"), posts().map { it.canonicalUrl }.toSet())
    }

    @Test fun share_same_url_twice_reports_already_saved() {
        share("https://twitter.com/a/status/1")
        assertTrue(share("https://x.com/a/status/1") is SaveOutcome.AlreadySaved)
        assertEquals(1, posts().size)
    }

    @Test fun capture_only_when_new_or_incomplete() = runBlocking {
        val id = (app.container.saveRepository.save("https://www.reddit.com/r/a/comments/1/t") as SaveOutcome.Enqueued).postId
        val dao = app.container.postDao
        fun post() = runBlocking { dao.getById(id)!! }
        assertTrue(needsCapture(SaveOutcome.Enqueued(id), post()))
        val again = SaveOutcome.AlreadySaved(id)
        for ((status, capture) in listOf(SaveStatus.PARTIAL to true, SaveStatus.FAILED to true, SaveStatus.OK to false, SaveStatus.PENDING to false)) {
            dao.setStatus(id, status, null)
            assertEquals(status.name, capture, needsCapture(again, post()))
        }
        // Threads también; cualquier otra red, nunca.
        val threads = (app.container.saveRepository.save("https://www.threads.net/@zuck/post/DIE2cjxy0hO") as SaveOutcome.Enqueued).postId
        assertTrue(needsCapture(SaveOutcome.Enqueued(threads), dao.getById(threads)!!))
        val web = (app.container.saveRepository.save("https://blog.example.com/p") as SaveOutcome.Enqueued).postId
        assertTrue(!needsCapture(SaveOutcome.Enqueued(web), dao.getById(web)!!))
    }

    @Test fun threads_ready_script_takes_the_post_code_from_where_the_page_is() {
        // Un enlace threads.com/share/… no trae el código: lo da la página al llegar a /@usuario/post/<código>.
        val js = com.d4vram.feedvault.save.PageCapture.readyScript(Network.THREADS)
        assertTrue(js, "location.pathname" in js)
    }
}
