package com.d4vram.feedvault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsVideoTest {
    @Test fun old_disabled_download_preference_is_ignored_but_wifi_preference_remains() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("video-test", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("video_download", false).putBoolean("video_wifi_only", true).commit()

        val settings = AppSettings(prefs)
        assertEquals(VideoSettings(wifiOnly = true), settings.video.value)
    }
}
