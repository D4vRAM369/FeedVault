package com.d4vram.feedvault.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Highlight
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.theme.HighlightColors
import com.d4vram.feedvault.ui.theme.LocalDarkTheme

/**
 * Portapapeles que, si se le pide justo antes, se queda con lo copiado en vez de copiarlo. Es la forma de saber qué
 * texto hay seleccionado: Compose no lo expone, pero su «Copiar» sí lo manda al portapapeles del entorno (LocalClipboard).
 */
private class CaptureClipboard(private val real: Clipboard) : Clipboard {
    private var pending: ((String) -> Unit)? = null
    private var armedAt = 0L

    fun captureNext(onText: (String) -> Unit) {
        pending = onText
        armedAt = SystemClock.uptimeMillis()
    }

    override suspend fun getClipEntry(): ClipEntry? = real.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        // Solo la copia que llega enseguida es la del subrayado: si algo falla, la siguiente copia normal no se pierde.
        val take = pending?.takeIf { SystemClock.uptimeMillis() - armedAt < 2_000 }
        pending = null
        if (take == null) return real.setClipEntry(clipEntry)
        val clip = clipEntry?.clipData
        take(if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString().orEmpty() else "")
    }

    override val nativeClipboard get() = real.nativeClipboard
}

/**
 * Cambia la barra de selección del texto del post por la de subrayar (mockup 1B): cuatro colores, nota, copiar y «⋯»
 * con el resto de acciones del sistema (Seleccionar todo, Compartir, Traducir…). [onPick]: texto, color y si se pidió nota.
 */
@Composable
fun HighlightTextMenu(onPick: (quote: String, color: Int, withNote: Boolean) -> Unit, content: @Composable () -> Unit) {
    val real = LocalClipboard.current
    val capture = remember(real) { CaptureClipboard(real) }
    val provider = remember { BarProvider() }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    CompositionLocalProvider(LocalClipboard provides capture, LocalTextContextMenuToolbarProvider provides provider) {
        Box(Modifier.onGloballyPositioned { coords = it }) {
            content()
            val request = provider.request
            val anchor = coords
            if (request != null && anchor != null) HighlightBar(request.session, request.data, { anchor }, capture, onPick)
        }
    }
}

/**
 * Lo que Compose pide al mostrar la barra de selección: se guarda la petición (la barra se pinta mientras exista) y se
 * espera hasta que la sesión se cierre (tocar fuera, elegir una acción, quitar la selección).
 */
private class BarProvider : TextContextMenuProvider {
    class Request(val data: TextContextMenuDataProvider, val session: TextContextMenuSession)

    var request by mutableStateOf<Request?>(null)
        private set

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        val session = object : TextContextMenuSession {
            override fun close() { done.complete(Unit) }
        }
        val mine = Request(dataProvider, session)
        request = mine
        try {
            done.await()
        } finally {
            if (request === mine) request = null
        }
    }
}

@Composable
private fun HighlightBar(
    session: TextContextMenuSession,
    data: TextContextMenuDataProvider,
    anchor: () -> LayoutCoordinates,
    capture: CaptureClipboard,
    onPick: (String, Int, Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val items = data.data().components.filterIsInstance<TextContextMenuItem>()
    val copy = items.firstOrNull { it.key == TextContextMenuKeys.CopyKey }
    val others = items.filter { it !== copy }
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    val below = with(LocalDensity.current) { 36.dp.roundToPx() } // bajo la selección, sin tapar las asas
    fun pick(color: Int, note: Boolean) {
        val c = copy ?: return
        capture.captureNext { text -> if (text.isNotBlank()) onPick(text.trim(), color, note) }
        c.onClick(session)
        session.close()
    }
    Popup(
        popupPositionProvider = remember(data, anchor) { BarPosition(data, anchor, gap, below) },
        onDismissRequest = { session.close() },
        // Sin foco: las asas de la selección siguen respondiendo con la barra abierta.
        properties = PopupProperties(focusable = false),
    ) {
        Surface(shape = RoundedCornerShape(50), color = cs.inverseSurface, contentColor = cs.inverseOnSurface, shadowElevation = 6.dp) {
            Row(Modifier.padding(horizontal = 4.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                if (copy != null) {
                    for (i in 0 until HighlightColors.COUNT) ColorDot(i, selected = false, ringColor = cs.inverseOnSurface) { pick(i, false) }
                    VerticalDivider(Modifier.padding(vertical = 14.dp, horizontal = 2.dp), color = cs.inverseOnSurface.copy(alpha = 0.3f))
                    FvIconButton(R.drawable.ic_edit_note, stringResource(R.string.highlight_with_note), { pick(0, true) }, tint = cs.inverseOnSurface)
                    FvIconButton(R.drawable.ic_content_copy, copy.label, { copy.onClick(session) }, tint = cs.inverseOnSurface)
                }
                if (others.isNotEmpty()) {
                    var more by remember { mutableStateOf(false) }
                    Box {
                        FvIconButton(R.drawable.ic_more_horiz, stringResource(R.string.highlight_more), { more = true }, tint = cs.inverseOnSurface)
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            others.forEach { item ->
                                DropdownMenuItem(text = { Text(item.label) }, onClick = { more = false; item.onClick(session) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Encima de la selección y centrada; si no cabe arriba, debajo. Todo en coordenadas de la ventana. */
private class BarPosition(
    private val data: TextContextMenuDataProvider,
    private val anchor: () -> LayoutCoordinates,
    private val gap: Int,
    private val below: Int,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val coords = anchor()
        val rect = data.contentBounds(coords)
        val top = coords.localToWindow(rect.topLeft)
        val bottom = coords.localToWindow(rect.bottomRight)
        val x = ((top.x + bottom.x) / 2 - popupContentSize.width / 2).toInt().coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = top.y.toInt() - popupContentSize.height - gap
        val y = if (above >= gap * 4) above else bottom.y.toInt() + below
        return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

/** Punto de color de 24 dp en un hueco de 44 dp (zona de toque). */
@Composable
private fun ColorDot(index: Int, selected: Boolean, ringColor: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val label = stringResource(R.string.highlight_color, index + 1)
    Box(
        Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp).background(HighlightColors.dot(index), CircleShape)
                .then(if (selected) Modifier.border(2.dp, ringColor, CircleShape).padding(2.dp) else Modifier),
        )
    }
}

/**
 * Mini barra al tocar un subrayado (como en el mockup): colores con el actual marcado, nota, quitar y «⋯» para la hoja
 * completa. Va encima de la línea del subrayado ([lineTop], en coordenadas de la ventana) o debajo si no cabe.
 */
@Composable
fun HighlightTapBar(
    highlight: Highlight,
    lineTop: Float,
    onColor: (Int) -> Unit,
    onNote: () -> Unit,
    onRemove: () -> Unit,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val line = with(LocalDensity.current) { 40.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(lineTop) {
            object : PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                    val x = (windowSize.width - popupContentSize.width) / 2
                    val above = lineTop.toInt() - popupContentSize.height - gap
                    val y = if (above >= gap * 8) above else lineTop.toInt() + line
                    return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
                }
            }
        },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(shape = RoundedCornerShape(50), color = cs.inverseSurface, contentColor = cs.inverseOnSurface, shadowElevation = 6.dp) {
            Row(Modifier.padding(horizontal = 4.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0 until HighlightColors.COUNT) ColorDot(i, selected = i == highlight.color, ringColor = cs.inverseOnSurface) { onColor(i); onDismiss() }
                VerticalDivider(Modifier.padding(vertical = 14.dp, horizontal = 2.dp), color = cs.inverseOnSurface.copy(alpha = 0.3f))
                FvIconButton(R.drawable.ic_edit_note, stringResource(R.string.highlight_note), { onDismiss(); onNote() }, tint = cs.inverseOnSurface)
                FvIconButton(R.drawable.ic_delete, stringResource(R.string.highlight_remove), { onDismiss(); onRemove() }, tint = cs.inverseOnSurface)
                FvIconButton(R.drawable.ic_more_horiz, stringResource(R.string.highlight_more), { onDismiss(); onMore() }, tint = cs.inverseOnSurface)
            }
        }
    }
}

/** Dónde está un subrayado en pantalla, para saltar a él desde la hoja (y en coordenadas de la raíz). */
class HighlightPositions {
    val y = mutableMapOf<Long, Float>()
}

/**
 * Un bloque de texto con sus subrayados pintados como «rotulador bajo» (mockup: color en la mitad inferior de la línea).
 * Tocar un subrayado lo abre ([onTap]); si coincide con un enlace, manda el enlace.
 */
@Composable
internal fun MarkedText(
    text: AnnotatedString,
    style: TextStyle,
    marks: List<Pair<IntRange, Highlight>>,
    onTap: (Highlight) -> Unit,
    positions: HighlightPositions?,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    softWrap: Boolean = true,
) {
    if (marks.isEmpty()) return Text(text, style = style, color = color, modifier = modifier, softWrap = softWrap)
    val dark = LocalDarkTheme.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val clickable = remember(text, marks) {
        buildAnnotatedString {
            append(text)
            for ((range, h) in marks) {
                if (text.getLinkAnnotations(range.first, range.last + 1).isNotEmpty()) continue
                addLink(LinkAnnotation.Clickable("highlight-${h.id}") { onTap(h) }, range.first, range.last + 1)
            }
        }
    }
    Text(
        clickable, style = style, color = color, softWrap = softWrap, onTextLayout = { layout = it },
        modifier = modifier
            .onGloballyPositioned { c ->
                val l = layout ?: return@onGloballyPositioned
                val y = c.positionInRoot().y
                for ((range, h) in marks) positions?.y?.set(h.id, y + l.getLineTop(l.getLineForOffset(range.first)))
            }
            .drawBehind {
                val l = layout ?: return@drawBehind
                val radius = CornerRadius(2.dp.toPx())
                for ((range, h) in marks) {
                    val end = (range.last + 1).coerceAtMost(l.layoutInput.text.length)
                    if (range.first >= end) continue
                    for (line in l.getLineForOffset(range.first)..l.getLineForOffset(end - 1)) {
                        val s = maxOf(range.first, l.getLineStart(line))
                        val e = minOf(end, l.getLineEnd(line, visibleEnd = true))
                        if (s >= e) continue
                        val a = l.getBoundingBox(s)
                        val b = l.getBoundingBox(e - 1)
                        val left = minOf(a.left, b.left)
                        val right = maxOf(a.right, b.right)
                        val baseline = l.getLineBaseline(line)
                        // Franja de la mitad de la letra hacia abajo: se ve de un vistazo sin tapar el texto.
                        val top = baseline - (baseline - l.getLineTop(line)) * 0.6f
                        val bottom = baseline + (l.getLineBottom(line) - baseline) * 0.6f
                        drawRoundRect(HighlightColors.marker(h.color, dark), Offset(left, top), Size(right - left, bottom - top), radius)
                    }
                }
            },
    )
}

/** Hoja de un subrayado: color, nota, copiar, tarjeta y quitar. La nota se guarda al cerrar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HighlightSheet(
    highlight: Highlight,
    startEditingNote: Boolean,
    onColor: (Int) -> Unit,
    onNote: (String) -> Unit,
    onCopy: () -> Unit,
    onCard: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var note by rememberSaveable(highlight.id) { mutableStateOf(highlight.note.orEmpty()) }
    val close = { if (note.trim() != highlight.note.orEmpty()) onNote(note); onDismiss() }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Quote(highlight, MaterialTheme.typography.bodyLarge, maxLines = 6)
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (i in 0 until HighlightColors.COUNT) ColorDot(i, selected = i == highlight.color, ringColor = cs.onSurface) { onColor(i) }
            }
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            OutlinedTextField(
                note, { note = it }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(stringResource(R.string.highlight_note)) }, minLines = 2,
            )
            if (startEditingNote) androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetAction(R.drawable.ic_content_copy, stringResource(R.string.highlight_copy), onCopy)
                SheetAction(R.drawable.ic_image, stringResource(R.string.card_share), { close(); onCard() })
                Spacer(Modifier.weight(1f))
                SheetAction(R.drawable.ic_delete, stringResource(R.string.highlight_remove), { onDelete(); onDismiss() }, cs.error)
            }
        }
    }
}

@Composable
private fun SheetAction(icon: Int, label: String, onClick: () -> Unit, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) =
    TextButton(onClick = onClick) {
        FvIcon(icon, null, size = 18.dp, tint = color)
        Spacer(Modifier.width(8.dp))
        Text(label, color = color)
    }

/** La frase con la barra de su color a la izquierda; debajo, la nota si la tiene. */
@Composable
fun Quote(highlight: Highlight, style: TextStyle, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(HighlightColors.dot(highlight.color), RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(highlight.quote, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            highlight.note?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FvIcon(R.drawable.ic_edit_note, null, size = 14.dp, tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Hoja «Subrayados de este post» (mockup 2A): en el orden del texto; tocar uno salta a él. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostHighlightsSheet(
    highlights: List<Highlight>,
    onJump: (Highlight) -> Unit,
    onRemove: (Highlight) -> Unit,
    onCopyAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                pluralStringResource(R.plurals.highlights_in_post, highlights.size, highlights.size),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(highlights, key = { it.id }) { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Quote(h, MaterialTheme.typography.bodyMedium, maxLines = 4, modifier = Modifier.weight(1f).clickable { onJump(h) }.padding(vertical = 8.dp))
                        FvIconButton(R.drawable.ic_delete, stringResource(R.string.highlight_remove), { onRemove(h) })
                    }
                }
            }
            TextButton(onClick = onCopyAll) { Text(stringResource(R.string.highlight_copy_all)) }
        }
    }
}
