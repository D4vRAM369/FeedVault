package com.d4vram.feedvault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsCompressionTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("t", Context.MODE_PRIVATE)

    @Test fun defaults_to_720p_and_no_compression_on_save() {
        assertEquals(CompressionSettings(720, false), AppSettings(prefs).compression.value)
    }

    @Test fun persists_compression_settings() {
        AppSettings(prefs).setCompression(CompressionSettings(480, true))
        assertEquals(CompressionSettings(480, true), AppSettings(prefs).compression.value)
    }

    @Test fun unknown_height_falls_back_to_720() {
        prefs.edit().putInt("video_max_height", 1080).apply()
        assertEquals(720, AppSettings(prefs).compression.value.maxHeight)
    }
}
