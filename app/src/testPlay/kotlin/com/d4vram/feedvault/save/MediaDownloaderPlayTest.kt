package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaDownloaderPlayTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun video_not_allowed_is_recorded_without_file_and_not_failure() = runTest {
        // Sin servidor: si intentara descargar, fallaría y sumaría un fallo.
        val result = MediaDownloader(Http.client(), tmp.root)
            .download(1, Network.YOUTUBE, listOf(ExtractedMedia(MediaType.VIDEO, "http://127.0.0.1:1/v.mp4")))
        assertEquals(0, result.failedCount)
        assertEquals(MediaType.VIDEO, result.media.single().type)
        assertNull(result.media.single().localPath)
    }
}
