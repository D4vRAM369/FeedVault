package com.d4vram.feedvault

import com.d4vram.feedvault.model.Network

/** Versión F-Droid: sin restricciones de tienda, se descarga todo. */
object StoreCapabilities {
    fun canDownloadVideo(network: Network): Boolean = true

    /** Enlace de donación (Buy Me a Coffee) en Acerca de. */
    const val SHOW_DONATE: Boolean = true
}
