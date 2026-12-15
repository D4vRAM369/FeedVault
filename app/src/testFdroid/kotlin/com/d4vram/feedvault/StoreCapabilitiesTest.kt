package com.d4vram.feedvault

import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreCapabilitiesTest {
    @Test fun fdroid_downloads_youtube_video() = assertTrue(StoreCapabilities.canDownloadVideo(Network.YOUTUBE))
    @Test fun fdroid_downloads_other_video() = assertTrue(StoreCapabilities.canDownloadVideo(Network.THREADS))
    @Test fun fdroid_shows_donation_link() = assertTrue(StoreCapabilities.SHOW_DONATE)
    @Test fun fdroid_credits_ytdlp() = assertTrue(StoreCapabilities.EXTRA_LIBRARIES.any { it.startsWith("yt-dlp") })
    @Test fun fdroid_self_update_follows_build_flag() = org.junit.Assert.assertEquals(BuildConfig.SELF_UPDATE, StoreCapabilities.SELF_UPDATE)
    @Test fun fdroid_has_reader_media_tools() = assertTrue(StoreCapabilities.READER_MEDIA_TOOLS)
}
