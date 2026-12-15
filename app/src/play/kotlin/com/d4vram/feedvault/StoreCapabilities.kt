package com.d4vram.feedvault

import android.content.Context
import com.d4vram.feedvault.extract.Extractor
import com.d4vram.feedvault.extract.VideoTool
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.VideoPolicy
import java.io.File

/**
 * Versión Play Store: la política de Google prohíbe descargar vídeo de YouTube.
 * Si Google rechaza algo más, se recorta AQUÍ y solo aquí (SPEC §3, D-004).
 */
object StoreCapabilities {
    const val READER_MEDIA_TOOLS: Boolean = false
    fun canDownloadVideo(network: Network): Boolean = network != Network.YOUTUBE

    /** Sin yt-dlp en Play (D-021): el vídeo va por los extractores propios o se queda sin bajar. */
    @Suppress("UNUSED_PARAMETER")
    fun videoExtractors(context: Context, dir: File, videoPolicy: () -> VideoPolicy, maxHeight: () -> Int): List<Extractor> = emptyList()

    @Suppress("UNUSED_PARAMETER")
    fun videoTool(context: Context): VideoTool? = null

    /** Sin enlace de donación: Google puede tratarlo como pago fuera de Play (política de pagos). */
    const val SHOW_DONATE: Boolean = false

    /** Software de terceros que solo lleva este flavor, para «Acerca de y licencias». */
    val EXTRA_LIBRARIES: List<String> = emptyList()

    /** Sin actualizador propio: Google Play prohíbe que una app se actualice fuera de Play (D-047). */
    const val SELF_UPDATE: Boolean = false

    /** Sin el consejo de parchear Instagram: Google puede tratarlo como facilitar modificar otra app (D-024). */
    const val SHOW_STORY_TIP: Boolean = false
}
