package com.d4vram.feedvault

import com.d4vram.feedvault.model.Network
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreCapabilitiesTest {
    @Test fun play_never_downloads_youtube_video() = assertFalse(StoreCapabilities.canDownloadVideo(Network.YOUTUBE))
    @Test fun play_downloads_other_video() = assertTrue(StoreCapabilities.canDownloadVideo(Network.INSTAGRAM))
    @Test fun play_hides_donation_link() = assertFalse(StoreCapabilities.SHOW_DONATE)
    @Test fun play_has_no_extra_libraries() = org.junit.Assert.assertTrue(StoreCapabilities.EXTRA_LIBRARIES.isEmpty())
    @Test fun play_has_no_self_update() = assertFalse(StoreCapabilities.SELF_UPDATE)
    @Test fun play_hides_unreleased_reader_media_tools() = assertFalse(StoreCapabilities.READER_MEDIA_TOOLS)
}
