package com.d4vram.feedvault.save

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Recomprime un vídeo guardado de H.264 a HEVC con Media3 Transformer (encoder por hardware del móvil).
 * Escribe a `<nombre>.hevc.part` y solo sustituye al original si [CompressionMath.accept] lo aprueba:
 * nunca queda un vídeo a medias, mudo o más grande. «Ya comprimido» = la pista de vídeo ya es HEVC (sin columna en Room).
 */
@OptIn(UnstableApi::class)
class VideoCompressor(private val context: Context) {

    /** ¿Hay encoder HEVC? Sin él, la pantalla lo avisa y no se encola nada. */
    fun hevcSupported(): Boolean = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(MimeTypes.VIDEO_H265, ignoreCase = true) }
    }

    /** Vídeo H.264 ([CompressionMath.compressibleMime]) que no se intentó ya sin éxito. Un archivo ilegible no se toca. */
    fun isCompressible(file: File): Boolean = !CompressionMath.notWorthIt(file) && CompressionMath.compressibleMime(tracks(file)?.video)

    /**
     * Bytes liberados; 0 si se descartó el resultado o falló (el original queda como estaba).
     * [onProgress] recibe 0..1 cada medio segundo mientras Transformer trabaja.
     */
    suspend fun compress(file: File, onProgress: suspend (Float) -> Unit = {}): Long {
        val original = tracks(file) ?: return 0
        if (!CompressionMath.compressibleMime(original.video)) return 0
        val before = file.length()
        val modified = file.lastModified()
        val part = File(file.parentFile, "${file.name}.hevc.part")
        try {
            val bitrate = CompressionMath.targetBitrate(original.videoBitrate, before, original.durationUs)
            val ok = export(file, part, bitrate, onProgress)
            if (!ok) return 0
            val out = tracks(part)
            val unchanged = file.length() == before && file.lastModified() == modified
            val accepted = out != null && CompressionMath.accept(
                before, part.length(), outHasHevc = out.video == MimeTypes.VIDEO_H265,
                originalHadAudio = original.hasAudio, outHasAudio = out.hasAudio, originalUnchanged = unchanged,
            )
            if (!accepted) {
                // Rechazado (ahorra poco, sin audio…): no volver a intentarlo. Si el original cambió, sí merece otro intento.
                android.util.Log.i("FeedVault", "compress rejected ${file.name} @${bitrate}bps: $before -> ${part.length()} B, out=${out?.video} audio=${original.hasAudio}->${out?.hasAudio} unchanged=$unchanged")
                if (unchanged) CompressionMath.skipMarker(file).writeBytes(ByteArray(0))
                return 0
            }
            android.util.Log.i("FeedVault", "compress accepted ${file.name} @${bitrate}bps: $before -> ${part.length()} B")
            if (!part.renameTo(file)) return 0
            return before - file.length()
        } finally {
            part.delete() // tras renameTo ya no existe; en cualquier otro caso (error, cancelación) no deja basura
        }
    }

    /** Transformer exige un hilo con Looper: se arranca, se consulta y se cancela en el principal. */
    private suspend fun export(input: File, output: File, bitrate: Int, onProgress: suspend (Float) -> Unit): Boolean = withContext(Dispatchers.Main) {
        var listener: ((Boolean) -> Unit)? = null
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H265)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(context)
                    // CBR: en VBR, el «suelo de calidad» de Android 12+ (vq-minimum-quality) sube el bitrate pedido y el
                    // HEVC salía casi tan grande como el H.264 (91 % en un Pixel 9a, error #46). Sin CBR, Media3 usa el por defecto.
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(bitrate).setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR).build(),
                    )
                    .build(),
            )
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { listener?.invoke(true) }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { listener?.invoke(false) }
            })
            .build()
        // Transformer no avisa del avance: se le pregunta cada medio segundo (getProgress, mismo hilo).
        val poll = launch {
            val holder = ProgressHolder()
            while (isActive) {
                delay(500)
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
            }
        }
        try {
            suspendCancellableCoroutine { cont ->
                listener = { ok -> if (cont.isActive) cont.resume(ok) }
                transformer.start(MediaItem.fromUri(android.net.Uri.fromFile(input)), output.absolutePath)
                val main = Handler(Looper.getMainLooper())
                cont.invokeOnCancellation { main.post { transformer.cancel() } }
            }
        } finally {
            poll.cancel()
        }
    }

    private class Tracks(val video: String?, val hasAudio: Boolean, val videoBitrate: Int?, val durationUs: Long)

    private fun tracks(file: File): Tracks? {
        if (!file.isFile) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val video = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            Tracks(
                video = video?.getString(MediaFormat.KEY_MIME),
                hasAudio = formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true },
                videoBitrate = video?.takeIf { it.containsKey(MediaFormat.KEY_BIT_RATE) }?.getInteger(MediaFormat.KEY_BIT_RATE),
                durationUs = video?.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }?.getLong(MediaFormat.KEY_DURATION) ?: 0,
            )
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }
}
