package com.d4vram.feedvault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.MediaScrim
import com.d4vram.feedvault.ui.theme.categoryColors
import java.io.File

/** Proporción para pintar un medio: la real si se conoce, acotada para que una foto muy alta no se coma la rejilla. */
fun Media.displayRatio(default: Float = 4f / 5f): Float {
    val w = width ?: return default
    val h = height ?: return default
    if (w <= 0 || h <= 0) return default
    return (w.toFloat() / h).coerceIn(2f / 3f, 16f / 9f)
}

/** Archivo de una ruta relativa de medios (`12/0.jpg`). */
@Composable
fun localFile(relativePath: String): File =
    (LocalContext.current.applicationContext as FeedVaultApp).container.vaultRepository.mediaFile(relativePath)

/** Archivo local de un medio, o null si no está en el móvil. */
@Composable
fun mediaFileOf(media: Media): File? = media.localPath?.let { localFile(it) }

/**
 * Portada de un medio: la imagen guardada, o un degradado del color de la categoría con un icono
 * cuando no hay copia local (vídeo sin miniatura todavía, imagen que no se descargó).
 */
@Composable
fun MediaCover(
    media: Media,
    hue: CategoryHue?,
    modifier: Modifier = Modifier,
    ratio: Float = media.displayRatio(),
    contentDescription: String? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val colors = categoryColors(hue)
    val file = mediaFileOf(media)?.takeIf { it.exists() }
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .background(Brush.linearGradient(listOf(colors.mediaTop, colors.mediaBottom))),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            // Vídeo: Coil saca un fotograma con VideoFrameDecoder (registrado en FeedVaultApp). Si falla, queda el degradado.
            AsyncImage(
                model = file,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (media.type == MediaType.VIDEO) PlayDisc()
        } else if (media.type == MediaType.VIDEO) {
            PlayDisc()
        } else {
            FvIcon(R.drawable.ic_image_not_supported, contentDescription, tint = colors.placeholderInk, size = 22.dp)
        }
        overlay()
    }
}

/** Disco de «reproducir» sobre un vídeo. */
@Composable
fun PlayDisc(size: androidx.compose.ui.unit.Dp = 44.dp) {
    Box(Modifier.size(size).background(MediaScrim, CircleShape), contentAlignment = Alignment.Center) {
        FvIcon(R.drawable.ic_play_arrow_fill, null, tint = Color.White, size = size * 0.64f)
    }
}

/** Píldora oscura sobre una foto («1/4», «0:45»). */
@Composable
fun BoxScope.MediaPill(text: String, alignment: Alignment, modifier: Modifier = Modifier) {
    Text(
        text,
        style = FeedVaultText.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = MaterialTheme.typography.labelSmall.fontSize),
        color = Color.White,
        modifier = modifier
            .align(alignment)
            .padding(8.dp)
            .background(MediaScrim, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Duración «m:ss» de un vídeo. */
fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
