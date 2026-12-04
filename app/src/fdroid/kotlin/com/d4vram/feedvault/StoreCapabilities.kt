package com.d4vram.feedvault

import android.content.Context
import com.d4vram.feedvault.extract.Extractor
import com.d4vram.feedvault.extract.YtDlpExtractor
import com.d4vram.feedvault.model.Network
import java.io.File

/** Versión F-Droid: sin restricciones de tienda, se descarga todo. */
object StoreCapabilities {
    fun canDownloadVideo(network: Network): Boolean = true

    /** Vídeo con yt-dlp (D-021). [dir]: carpeta temporal donde deja los archivos. */
    fun videoExtractors(context: Context, dir: File): List<Extractor> = listOf(YtDlpExtractor(context, dir))

    /** Enlace de donación (Buy Me a Coffee) en Acerca de. */
    const val SHOW_DONATE: Boolean = true
}
