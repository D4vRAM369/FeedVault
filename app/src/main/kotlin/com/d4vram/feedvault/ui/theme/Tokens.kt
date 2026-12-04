package com.d4vram.feedvault.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.unit.dp

/** Espaciado del contrato visual (rejilla de 4 dp). */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val reading = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** Movimiento «marea»: suave, sin rebote. Marea 680 ms; carrusel 420 ms; el resto, el estándar de M3. */
object Motion {
    val TideEasing = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)
    const val MAREA_PAGE_MS = 680
    const val CAROUSEL_MS = 420
}

/** Objetivo táctil mínimo (RNF-04). */
val MinTouchTarget = 48.dp
