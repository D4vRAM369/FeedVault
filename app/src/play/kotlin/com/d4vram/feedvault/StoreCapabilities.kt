package com.d4vram.feedvault

import com.d4vram.feedvault.model.Network

/**
 * Versión Play Store: la política de Google prohíbe descargar vídeo de YouTube.
 * Si Google rechaza algo más, se recorta AQUÍ y solo aquí (SPEC §3, D-004).
 */
object StoreCapabilities {
    fun canDownloadVideo(network: Network): Boolean = network != Network.YOUTUBE
}
