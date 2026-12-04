package com.d4vram.feedvault.share

import com.d4vram.feedvault.data.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedFilesTest {
    @Test fun only_videos_and_photos_are_kept() {
        assertEquals(MediaType.VIDEO, mediaType("video/mp4"))
        assertEquals(MediaType.IMAGE, mediaType("image/jpeg"))
        assertEquals(MediaType.GIF, mediaType("image/gif"))
        assertNull(mediaType("application/pdf"))
    }
}
