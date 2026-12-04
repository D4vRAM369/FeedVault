package com.d4vram.feedvault.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// Contrato visual: chips sm · tarjetas lg · hojas xl (esquinas de arriba) · botones redondos.
internal val FeedVaultShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp), // insignia de red
    small = RoundedCornerShape(8.dp), // chips de filtro, snackbar
    medium = RoundedCornerShape(12.dp), // miniaturas
    large = RoundedCornerShape(16.dp), // tarjetas de post
    extraLarge = RoundedCornerShape(28.dp), // hojas inferiores
)
