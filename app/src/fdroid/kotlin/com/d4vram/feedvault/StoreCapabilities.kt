package com.d4vram.feedvault

import android.content.Context
import com.d4vram.feedvault.extract.Extractor
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.extract.VideoTool
import com.d4vram.feedvault.extract.YtDlpUpdater
import com.d4vram.feedvault.extract.YtDlpExtractor
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.VideoPolicy
import java.io.File

/** Versión F-Droid: sin restricciones de tienda, se descarga todo. */
object StoreCapabilities {
    const val READER_MEDIA_TOOLS: Boolean = true
    fun canDownloadVideo(network: Network): Boolean = true

    /** Vídeo con yt-dlp (D-021). [dir]: carpeta temporal donde deja los archivos; [videoPolicy]: ajustes de vídeo; [maxHeight]: tope de calidad. */
    fun videoExtractors(context: Context, dir: File, videoPolicy: () -> VideoPolicy, maxHeight: () -> Int): List<Extractor> =
        listOf(YtDlpExtractor(context, dir, videoTool(context), videoPolicy, maxHeight))

    /** yt-dlp y su actualización verificada (D-021). */
    fun videoTool(context: Context): VideoTool? = YtDlpUpdater(context, Http.client())

    /** Enlace de donación (Buy Me a Coffee) en Acerca de. */
    const val SHOW_DONATE: Boolean = true

    /** Software de terceros que solo lleva este flavor, para «Acerca de y licencias». */
    val EXTRA_LIBRARIES: List<String> = listOf(
        "yt-dlp · Unlicense",
        "youtubedl-android · GPL-3.0",
        "Python · PSF License",
        "Bouncy Castle · MIT",
    )

    /** Actualizador propio (D-047): en la build de GitHub; la receta de F-Droid lo apaga con -PselfUpdate=false. */
    val SELF_UPDATE: Boolean = BuildConfig.SELF_UPDATE

    /** Consejo «historias de Instagram con LSPatch + Eclipse 2» (D-024). */
    const val SHOW_STORY_TIP: Boolean = true
}
