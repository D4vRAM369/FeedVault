package com.d4vram.feedvault.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors

/** Icono Material Symbols Rounded (drawables `ic_*`). */
@Composable
fun FvIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
) = Icon(painterResource(icon), contentDescription, modifier.size(size), tint = tint)

/** Botón de solo icono, 48 dp (RNF-04). La descripción es obligatoria para TalkBack. */
@Composable
fun FvIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) = IconButton(onClick = onClick, modifier = modifier) { FvIcon(icon, contentDescription, tint = tint) }

/** Marca de FeedVault: el anillo de la cámara acorazada con la línea de marea dentro. */
@Composable
fun VaultGlyph(modifier: Modifier = Modifier, color: Color = LocalContentColor.current, strokeWidth: Float = 4.5f) {
    Canvas(modifier) {
        val k = size.minDimension / 48f
        scale(k, k, pivot = Offset.Zero) {
            drawCircle(color, radius = 17.5f, center = Offset(24f, 24f), style = Stroke(strokeWidth))
            drawPath(TidePath, color)
        }
    }
}

// Ola cerrada por el arco inferior del círculo interior (SVG del diseño: «M12.17 26C16 23 … A12 12 0 0 1 12.17 26Z»).
private val TidePath = Path().apply {
    moveTo(12.17f, 26f)
    cubicTo(16f, 23f, 20f, 23f, 24f, 26f)
    cubicTo(28f, 29f, 32f, 29f, 35.83f, 26f)
    // Arco de radio 12 centrado en (24, 24) de vuelta al punto inicial, por abajo.
    arcTo(
        rect = androidx.compose.ui.geometry.Rect(12f, 12f, 36f, 36f),
        startAngleDegrees = 9.59f, sweepAngleDegrees = 160.82f, forceMoveTo = false,
    )
    close()
}

/** Insignia de red: neutra, texto en mayúsculas con un punto del color de la red delante (D-029). */
@Composable
fun NetworkBadge(network: Network, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (com.d4vram.feedvault.ui.theme.hasNetworkDot(network)) {
            val dot = com.d4vram.feedvault.ui.theme.networkDotColor(network) ?: MaterialTheme.colorScheme.onSurface
            Box(Modifier.size(6.dp).background(dot, CircleShape))
        }
        Text(network.displayName().uppercase(), style = FeedVaultText.networkBadge, color = ink)
    }
}

/** «Pestaña de índice»: trazo corto del color de la categoría. Nunca un borde de color completo. */
@Composable
fun CategoryTab(hue: CategoryHue?, modifier: Modifier = Modifier, width: Dp = 18.dp) {
    Box(modifier.width(width).height(4.dp).background(categoryColors(hue).dot, RoundedCornerShape(2.dp)))
}

/** Pestaña + nombre de la categoría en mayúsculas («Sin categoría» si no tiene). */
@Composable
fun CategoryLabel(hue: CategoryHue?, name: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryTab(hue)
        Text(
            (name ?: stringResource(R.string.category_unsorted)).uppercase(),
            style = FeedVaultText.overline,
            color = categoryColors(hue).ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Chip de filtro del diseño: 32 dp de alto, esquinas de 8 dp. Sin seleccionar: contorno; seleccionado:
 * relleno (tonal o el tinte de la categoría). El área táctil llega a 48 dp con el padding vertical.
 */
@Composable
fun FvChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainer: Color = MaterialTheme.colorScheme.secondaryContainer,
    selectedContent: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    leading: (@Composable () -> Unit)? = null,
    trailingCaret: Boolean = false,
) {
    val shape = MaterialTheme.shapes.small
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) selectedContainer else Color.Transparent,
        contentColor = if (selected) selectedContent else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .padding(vertical = 8.dp)
            .height(32.dp)
            .semantics { this.selected = selected; role = Role.Checkbox }
            .then(if (selected) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)),
    ) {
        Row(
            Modifier.padding(start = if (leading != null) 10.dp else 12.dp, end = if (trailingCaret) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leading?.invoke()
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize * 13f / 14f))
            if (trailingCaret) FvIcon(R.drawable.ic_arrow_drop_down, null, size = 18.dp)
        }
    }
}

/** Punto de color (chips de categoría). */
@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).background(color, CircleShape))

/**
 * Estado vacío del contrato visual: disco con glifo · titular serif · una línea de por qué · una acción.
 */
@Composable
fun EmptyState(
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    glyph: @Composable () -> Unit,
    discSize: Dp = 72.dp,
    discColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    discContent: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    action: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Column(
        modifier.padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(shape = CircleShape, color = discColor, contentColor = discContent, modifier = Modifier.size(discSize)) {
            Box(contentAlignment = Alignment.Center) { glyph() }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        body?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        extra?.invoke()
        action?.invoke()
    }
}
