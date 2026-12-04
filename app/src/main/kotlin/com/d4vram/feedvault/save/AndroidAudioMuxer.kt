package com.d4vram.feedvault.save

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Une vídeo y audio con MediaExtractor + MediaMuxer, del propio Android: sin recodificar ni dependencias.
 * Copia primero todas las muestras de vídeo y luego las de audio; el reproductor lee el archivo local sin problema.
 * ponytail: sin intercalar pistas; intercalar por tiempo si algún reproductor se atasca.
 */
object AndroidAudioMuxer : AudioMuxer {
    override fun mux(video: File, audio: File, out: File): Boolean = runCatching {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val sources = mutableListOf<Pair<MediaExtractor, Int>>()
        try {
            for ((file, prefix) in listOf(video to "video/", audio to "audio/")) {
                val extractor = MediaExtractor().also { sources += it to -1 }
                extractor.setDataSource(file.path)
                val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith(prefix) }
                extractor.selectTrack(track)
                sources[sources.lastIndex] = extractor to muxer.addTrack(extractor.getTrackFormat(track))
            }
            muxer.start()
            val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            for ((extractor, track) in sources) {
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    // SAMPLE_FLAG_SYNC y BUFFER_FLAG_KEY_FRAME valen lo mismo (1).
                    info.set(0, size, extractor.sampleTime, extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, buffer, info)
                    extractor.advance()
                }
            }
            muxer.stop()
            true
        } finally {
            sources.forEach { it.first.release() }
            muxer.release()
        }
    }.getOrDefault(false)
}
