package com.d4vram.feedvault.ui.reader

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.InlineMedia
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.ui.components.PostUi
import com.d4vram.feedvault.ui.components.localFile
import com.d4vram.feedvault.ui.components.mediaFileOf
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.format.initials
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.InstrumentSans
import com.d4vram.feedvault.ui.theme.NewsreaderText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Los tres estilos de la tarjeta para compartir (mockup aprobado, 2026-12-17). */
enum class CardStyle(val label: Int) { PAPER(R.string.card_style_paper), TIDE(R.string.card_style_tide), POST(R.string.card_style_post) }

/** Texto de la tarjeta: sin Markdown ni marcas de medios, cortado por palabra a [max] letras con «…». Sin texto, el título. */
fun cardText(text: String?, title: String?, max: Int = 280): String {
    val plain = text?.takeIf { it.isNotBlank() }?.let { InlineMedia.MARK.replace(it, "") }?.let(Markdown::plain)
        ?.replace(Regex("\n{3,}"), "\n\n")?.trim()
    val full = plain?.takeIf { it.isNotEmpty() } ?: title?.trim().orEmpty()
    if (full.length <= max) return full
    val cut = full.take(max).substringBeforeLast(' ').trimEnd(',', ';', ':', '.', ' ', '\n')
    return "$cut…"
}

private const val CARD_DP = 360 // lado de la tarjeta en pantalla; la imagen sale a 1080 px
private const val CARD_PX = 1080

/**
 * La tarjeta. Tamaño fijo y letra sin escalar (la del sistema no cambia la imagen). Colores del tema: en modo oscuro,
 * la tarjeta también lo es.
 */
@Composable
fun ShareCard(item: PostUi, style: CardStyle, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        val cs = MaterialTheme.colorScheme
        val text = remember(item.post.text, item.post.title) { cardText(item.post.text, item.post.title) }
        val handle = item.post.authorHandle?.takeIf { it.isNotBlank() && it != item.author }
        val network = item.post.network.displayName()
        Box(modifier.requiredSize(CARD_DP.dp)) { // required: dentro de la vista previa (más pequeña) no se encoge
            when (style) {
                CardStyle.PAPER -> Column(Modifier.fillMaxSize().background(cs.surfaceContainerLow).padding(28.dp)) {
                    Text("“", style = MaterialTheme.typography.displayMedium.copy(fontFamily = NewsreaderText), color = cs.primary, modifier = Modifier.height(40.dp))
                    Text(
                        text, Modifier.weight(1f), color = cs.onSurface, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = NewsreaderText, fontWeight = FontWeight.Normal, fontSize = fitSize(text), lineHeight = fitSize(text) * 1.28f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(item.author, handle).joinToString(" · "), Modifier.weight(1f), style = FeedVaultText.meta, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Pill(network, cs.primaryContainer, cs.onPrimaryContainer)
                    }
                    Spacer(Modifier.height(12.dp))
                    Brand(cs.primary)
                }
                CardStyle.TIDE -> Column(
                    Modifier.fillMaxSize().background(Brush.linearGradient(listOf(cs.primary, lerp(cs.primary, cs.primaryContainer, 0.45f)))).padding(22.dp),
                ) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.onPrimary.copy(alpha = 0.12f)).padding(18.dp),
                    ) {
                        Text(
                            text, Modifier.weight(1f), color = cs.onPrimary, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = NewsreaderText, fontWeight = FontWeight.Normal, fontSize = fitSize(text) * 0.92f, lineHeight = fitSize(text) * 1.2f),
                        )
                        Text(listOfNotNull(item.author, handle, network).joinToString(" · "), style = FeedVaultText.meta, color = cs.onPrimary.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(12.dp))
                    Brand(cs.onPrimary)
                }
                CardStyle.POST -> Column(Modifier.fillMaxSize().background(cs.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CardAvatar(item)
                        Column(Modifier.weight(1f)) {
                            Text(item.author, style = FeedVaultText.author, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            handle?.let { Text(it, style = FeedVaultText.meta, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        Pill(network, cs.surfaceContainerHigh, cs.onSurfaceVariant)
                    }
                    val image = item.media.firstOrNull { it.type == MediaType.IMAGE } ?: item.media.firstOrNull()
                    val file = image?.let { mediaFileOf(it) }?.takeIf { it.exists() }
                    Text(
                        text, Modifier.weight(1f, fill = file == null), color = cs.onSurface, overflow = TextOverflow.Ellipsis,
                        maxLines = if (file != null) 4 else Int.MAX_VALUE, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    )
                    if (file != null) {
                        AsyncImage(softwareImage(file), null, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatDate(item.post.publishedAt ?: item.post.savedAt), Modifier.weight(1f), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                        Brand(cs.primary, short = true)
                    }
                }
            }
        }
    }
}

/** Fotos sin «bitmap de hardware»: la imagen final se pinta en un lienzo de software, que no los admite (error #97). */
@Composable
private fun softwareImage(file: File) =
    coil3.request.ImageRequest.Builder(LocalContext.current).data(file).allowHardware(false).build()

/** Letra más grande cuanto más corto el texto, para que una frase llene la tarjeta y un párrafo quepa. */
private fun fitSize(text: String) = when {
    text.length < 80 -> 26.sp
    text.length < 160 -> 22.sp
    else -> 18.sp
}

@Composable
private fun Pill(text: String, background: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color) =
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).background(background).padding(horizontal = 7.dp, vertical = 2.dp), style = FeedVaultText.overline, color = ink)

/**
 * La marca: el icono real de la app (sus dos capas, fondo y silueta, como las pinta el launcher) y «Guardado en
 * FeedVault». Las capas miden 108 y el launcher solo enseña las 72 centrales: se pintan a 1,5× y se recortan en círculo.
 */
@Composable
private fun Brand(color: androidx.compose.ui.graphics.Color, short: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(20.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(30.dp))
            androidx.compose.foundation.Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(30.dp))
        }
        Text(stringResource(if (short) R.string.app_name else R.string.card_brand), style = FeedVaultText.overline.copy(fontFamily = InstrumentSans), color = color)
    }
}

@Composable
private fun CardAvatar(item: PostUi) {
    val cs = MaterialTheme.colorScheme
    val avatar = item.post.authorAvatarPath?.let { localFile(it) }?.takeIf { it.exists() }
    Box(Modifier.size(36.dp).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (avatar != null) AsyncImage(softwareImage(avatar), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(initials(item.author), style = FeedVaultText.author, color = cs.onSurfaceVariant)
    }
}

/**
 * Vista previa con el selector de estilo y «Compartir». Lo que se ve es lo que se graba: la tarjeta se dibuja en una
 * [GraphicsLayer] y esa capa se vuelve a pintar a 1080 px (vectorial: el texto sale nítido, no ampliado).
 */
@Composable
fun ShareCardDialog(item: PostUi, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    var style by rememberSaveable { mutableStateOf(CardStyle.PAPER) }
    val chooserTitle = stringResource(R.string.card_share)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Escalada para caber en el diálogo; la grabación es de la tarjeta a tamaño real.
            Box(Modifier.size(296.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                ShareCard(
                    item, style,
                    Modifier.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        scale(296f / CARD_DP, Offset(size.width / 2, size.height / 2)) { drawLayer(layer) }
                    },
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                CardStyle.entries.forEachIndexed { i, s ->
                    SegmentedButton(selected = style == s, onClick = { style = s }, shape = SegmentedButtonDefaults.itemShape(i, CardStyle.entries.size)) {
                        Text(stringResource(s.label), maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = {
                    scope.launch {
                        // Pintar la capa, en el hilo principal: vuelve a ejecutar el dibujo de Compose, que solo admite ese hilo.
                        val bitmap = renderCard(layer)
                        val file = withContext(Dispatchers.IO) { writePng(context, bitmap) } // comprimir sí, fuera
                        send(context, file, item.post.originalUrl, chooserTitle)
                        onDismiss()
                    }
                }) { Text(stringResource(R.string.card_share_button)) }
            }
        }
    }
}

/** Vuelve a pintar la capa en un lienzo de 1080 × 1080. Solo en el hilo principal (error #97). */
private fun renderCard(layer: GraphicsLayer): ImageBitmap {
    val bitmap = ImageBitmap(CARD_PX, CARD_PX)
    val factor = CARD_PX / layer.size.width.toFloat()
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), IntSize(CARD_PX, CARD_PX).toSize()) {
        scale(factor, Offset.Zero) { drawLayer(layer) }
    }
    return bitmap
}

/** La guarda en `cache/share/`, la carpeta que expone el FileProvider. */
private fun writePng(context: Context, bitmap: ImageBitmap): File {
    val file = File(context.cacheDir, "share/FeedVault-card.png").apply { parentFile?.mkdirs() }
    file.outputStream().use { bitmap.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    return file
}

/** La imagen y, como texto acompañante, el enlace al original (no va dentro: puede haber desaparecido). */
private fun send(context: Context, file: File, url: String, title: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, url)
        clipData = ClipData.newUri(context.contentResolver, file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}
