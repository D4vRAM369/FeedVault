package com.d4vram.feedvault.ui.theme

import androidx.compose.ui.graphics.Color
import com.d4vram.feedvault.model.Network

/**
 * Color del punto de la insignia de red (D-029): solo un punto, nunca relleno, para que el color grande de la
 * tarjeta siga siendo el de la categoría. null = red monocroma (Threads, X, TikTok): el punto usa el color del
 * texto, negro en tema claro y blanco en oscuro. WEB y LOCAL no llevan punto (ver [hasNetworkDot]).
 */
fun networkDotColor(network: Network): Color? = when (network) {
    Network.YOUTUBE -> Color(0xFFFF0000)
    Network.PINTEREST -> Color(0xFFE60023)
    Network.REDDIT -> Color(0xFFFF4500)
    Network.QUORA -> Color(0xFFB92B27)
    Network.INSTAGRAM -> Color(0xFFE1306C)
    Network.BLUESKY -> Color(0xFF1185FE)
    Network.FACEBOOK -> Color(0xFF1877F2)
    Network.MASTODON -> Color(0xFF6364FF)
    Network.THREADS, Network.X, Network.TIKTOK, Network.WEB, Network.LOCAL -> null
}

fun hasNetworkDot(network: Network) = network != Network.WEB && network != Network.LOCAL
