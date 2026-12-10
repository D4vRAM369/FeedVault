package com.d4vram.feedvault.save

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionMathTest {
    @Test fun estimate_is_55_percent() = assertEquals(55_000_000L, CompressionMath.estimate(100_000_000))

    @Test fun target_bitrate_is_55_percent_of_source() = assertEquals(1_100_000, CompressionMath.targetBitrate(2_000_000, 0, 0))

    @Test fun target_bitrate_without_metadata_uses_size_over_duration_minus_audio() =
        assertEquals((8_000_000 - 128_000) * 55 / 100, CompressionMath.targetBitrate(null, 10_000_000, 10_000_000))

    @Test fun target_bitrate_never_below_floor() = assertEquals(200_000, CompressionMath.targetBitrate(null, 1000, 10_000_000))

    @Test fun target_bitrate_with_unknown_duration_uses_floor() = assertEquals(200_000, CompressionMath.targetBitrate(null, 10_000_000, 0))

    @Test fun accepts_up_to_80_percent() {
        assertTrue(CompressionMath.accept(100, 80, outHasHevc = true, originalHadAudio = true, outHasAudio = true, originalUnchanged = true))
        assertFalse(CompressionMath.accept(100, 81, outHasHevc = true, originalHadAudio = true, outHasAudio = true, originalUnchanged = true))
    }

    @Test fun rejects_without_hevc() = assertFalse(CompressionMath.accept(100, 50, outHasHevc = false, originalHadAudio = true, outHasAudio = true, originalUnchanged = true))

    @Test fun rejects_lost_audio() = assertFalse(CompressionMath.accept(100, 50, outHasHevc = true, originalHadAudio = true, outHasAudio = false, originalUnchanged = true))

    @Test fun accepts_silent_video_that_was_silent() = assertTrue(CompressionMath.accept(100, 50, outHasHevc = true, originalHadAudio = false, outHasAudio = false, originalUnchanged = true))

    @Test fun rejects_empty_output() = assertFalse(CompressionMath.accept(100, 0, outHasHevc = true, originalHadAudio = false, outHasAudio = false, originalUnchanged = true))

    @Test fun post_fraction_spreads_progress_over_its_videos() {
        assertEquals(0.25f, CompressionMath.postFraction(videoIndex = 0, videoCount = 2, videoFraction = 0.5f), 1e-6f)
        assertEquals(0.75f, CompressionMath.postFraction(videoIndex = 1, videoCount = 2, videoFraction = 0.5f), 1e-6f)
    }

    @Test fun overall_fraction_counts_finished_posts() {
        assertEquals(0.375f, CompressionMath.overall(index = 2, total = 4, postFraction = 0.5f), 1e-6f)
        assertEquals(1f, CompressionMath.overall(index = 4, total = 4, postFraction = 1f), 1e-6f)
    }

    @Test fun rejects_when_original_changed_meanwhile() =
        assertFalse(CompressionMath.accept(100, 50, outHasHevc = true, originalHadAudio = true, outHasAudio = true, originalUnchanged = false))

    @Test fun only_h264_is_compressible() {
        assertTrue(CompressionMath.compressibleMime("video/avc"))
        assertFalse(CompressionMath.compressibleMime("video/hevc"))
        assertFalse(CompressionMath.compressibleMime("video/x-vnd.on2.vp9"))
        assertFalse(CompressionMath.compressibleMime("video/av01"))
        assertFalse(CompressionMath.compressibleMime(null))
    }

    @Test fun skip_marker_holds_until_the_video_changes() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val video = java.io.File(dir, "0.mp4").apply { writeBytes(ByteArray(10)); setLastModified(1_000_000) }
        assertFalse(CompressionMath.notWorthIt(video))
        CompressionMath.skipMarker(video).apply { writeBytes(ByteArray(0)); setLastModified(2_000_000) }
        assertTrue(CompressionMath.notWorthIt(video))
        video.setLastModified(3_000_000) // «Regenerar medios» bajó otro
        assertFalse(CompressionMath.notWorthIt(video))
        dir.deleteRecursively()
    }
}
