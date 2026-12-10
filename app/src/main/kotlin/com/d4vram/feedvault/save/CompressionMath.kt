package com.d4vram.feedvault.save

import java.io.File

/**
 * Cuentas de la compresión a HEVC, sin Android para poder probarlas. HEVC da la misma calidad visual que
 * H.264 con ~la mitad de bits: pedimos el 55 % del bitrate de origen y solo aceptamos si ahorra de verdad.
 */
object CompressionMath {
    private const val KEEP_PERCENT = 55
    private const val ACCEPT_MAX_PERCENT = 80
    private const val AUDIO_BPS = 128_000
    private const val MIN_BPS = 200_000

    /** Lo que ocuparía un vídeo H.264 tras comprimirlo (para la lista: «212 MB → ≈ 117 MB»). */
    fun estimate(bytes: Long): Long = bytes * KEEP_PERCENT / 100

    /**
     * Bitrate a pedir al encoder. El por defecto de Transformer puede salir MAYOR que el original.
     * Sin bitrate en el archivo, se deduce del tamaño y la duración, quitando lo que suele ocupar el audio.
     */
    fun targetBitrate(videoBitrate: Int?, fileBytes: Long, durationUs: Long): Int {
        val source = videoBitrate?.takeIf { it > 0 }?.toLong()
            ?: if (durationUs > 0) fileBytes * 8 * 1_000_000 / durationUs - AUDIO_BPS else 0
        return (source * KEEP_PERCENT / 100).toInt().coerceAtLeast(MIN_BPS)
    }

    /**
     * Solo sustituye al original si el resultado es HEVC, no pierde el audio, ahorra al menos un 20 % y el original
     * sigue siendo el mismo ([originalUnchanged]: «Regenerar medios» pudo bajar otro mientras se comprimía).
     */
    fun accept(originalBytes: Long, outBytes: Long, outHasHevc: Boolean, originalHadAudio: Boolean, outHasAudio: Boolean, originalUnchanged: Boolean): Boolean =
        originalUnchanged && outHasHevc && outBytes > 0 && (outHasAudio || !originalHadAudio) && outBytes * 100 <= originalBytes * ACCEPT_MAX_PERCENT

    /**
     * Solo H.264: es lo que baja FeedVault y donde HEVC ahorra sin perder. VP9 y AV1 ya son eficientes: al 55 % de su
     * bitrate perderían calidad sin avisar. HEVC ya está comprimido.
     */
    fun compressibleMime(mime: String?): Boolean = mime == "video/avc"

    /** Progreso del post (0..1) cuando tiene varios vídeos: cada uno pesa lo mismo. */
    fun postFraction(videoIndex: Int, videoCount: Int, videoFraction: Float): Float =
        ((videoIndex + videoFraction) / videoCount.coerceAtLeast(1)).coerceIn(0f, 1f)

    /** Progreso de la tanda (0..1): [index] es 1-based, como en «Comprimiendo 2 de 4». */
    fun overall(index: Int, total: Int, postFraction: Float): Float =
        ((index - 1 + postFraction) / total.coerceAtLeast(1)).coerceIn(0f, 1f)

    /**
     * Marca «se intentó y no compensaba» junto al vídeo: sin ella, un resultado rechazado por [accept] deja el vídeo en
     * H.264 y vuelve a la lista de pendientes en cada tanda, para siempre. Un archivo vacío evita una migración de Room.
     */
    // «-cbr»: las marcas que dejó el modo VBR (que nunca comprimía) no cuentan; esos vídeos merecen otro intento.
    fun skipMarker(video: File) = File(video.parentFile, "${video.name}.nohevc-cbr")

    /** La marca caduca si el vídeo es posterior a ella («Regenerar medios» bajó otro): ese merece otro intento. */
    fun notWorthIt(video: File): Boolean = skipMarker(video).let { it.isFile && it.lastModified() >= video.lastModified() }
}
