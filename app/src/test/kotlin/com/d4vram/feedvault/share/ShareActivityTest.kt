package com.d4vram.feedvault.share

import android.content.Intent
import android.os.Looper
import com.d4vram.feedvault.R
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.FakeExtractor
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
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class ShareActivityTest {
    private val app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false)))

    @After fun tearDown() = app.container.db.close()

    /** Comparte el texto y espera a que la actividad termine (Room trabaja en otro hilo). */
    private fun share(text: String): ShareActivity {
        val intent = Intent(app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val activity = Robolectric.buildActivity(ShareActivity::class.java, intent).setup().get()
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (activity.isFinishing) return activity
            Thread.sleep(10)
        }
        return activity
    }

    private fun posts() = runBlocking { app.container.postDao.observeAll().first() }

    @Test fun share_with_url_inserts_post_shows_saving_toast_and_finishes() {
        val activity = share("Mira https://blog.example.com/p")
        assertTrue(activity.isFinishing)
        assertEquals(app.getString(R.string.share_saving), ShadowToast.getTextOfLatestToast())
        assertEquals("https://blog.example.com/p", posts().single().canonicalUrl)
    }

    @Test fun share_without_url_shows_no_link_toast_and_inserts_nothing() {
        val activity = share("solo texto")
        assertTrue(activity.isFinishing)
        assertEquals(app.getString(R.string.share_no_link), ShadowToast.getTextOfLatestToast())
        assertTrue(posts().isEmpty())
    }

    @Test fun share_same_url_twice_shows_already_saved() {
        share("https://twitter.com/a/status/1")
        share("https://x.com/a/status/1")
        assertEquals(app.getString(R.string.share_already_saved), ShadowToast.getTextOfLatestToast())
        assertEquals(1, posts().size)
    }
}
