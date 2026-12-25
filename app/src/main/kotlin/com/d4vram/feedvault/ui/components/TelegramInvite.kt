package com.d4vram.feedvault.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.theme.MinTouchTarget
import com.d4vram.feedvault.ui.theme.Space
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.launch

/** Grupo de Telegram de la comunidad: la hoja lo enseña y Ajustes lo deja siempre a mano. */
internal const val TELEGRAM_GROUP = "https://t.me/D4vRAM369_Apps"

/** Con menos posts, la persona aún no sabe qué le falta a la app. */
private const val INVITE_MIN_POSTS = 5

/** La primera vez y dos recordatorios; quien los cierra todos ya ha contestado. */
private const val INVITE_MAX_TIMES = 3
private const val INVITE_DAYS_BETWEEN = 14

/**
 * Si toca enseñar la invitación. [opened]: ya abrió el grupo desde la app (si se unió, no se puede saber).
 * [direct]: se entró a algo concreto (un post, un aviso, el widget). [lastDay] y [today], en días epoch.
 */
internal fun telegramInviteDue(
    opened: Boolean, onboardingDone: Boolean, direct: Boolean, posts: Int, shown: Int, lastDay: Long, today: Long,
): Boolean = !opened && onboardingDone && !direct && posts >= INVITE_MIN_POSTS &&
    shown < INVITE_MAX_TIMES && (shown == 0 || today - lastDay >= INVITE_DAYS_BETWEEN)

/** Las novedades van detrás de la invitación. [invite] es null mientras no se sabe si toca. */
internal fun releaseNotesDue(pending: Boolean, invite: Boolean?): Boolean = pending && invite == false

/** Invitación al grupo: un mensaje a medio escribir flota en la marea. [onClose] se llama al acabar de bajar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegramInviteSheet(onOpen: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = null,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            DraftOnTheTide()
            Column(Modifier.fillMaxWidth().padding(start = Space.xl, end = Space.xl, top = Space.xl, bottom = Space.l)) {
                Text(stringResource(R.string.telegram_invite_title), Modifier.semantics { heading() }, style = type.headlineSmall)
                Text(stringResource(R.string.telegram_invite_body), Modifier.padding(top = Space.s), style = type.bodyMedium, color = cs.onSurfaceVariant)
                Button(
                    onClick = { onOpen(); onClose() },
                    modifier = Modifier.fillMaxWidth().padding(top = Space.reading).heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.telegram_invite_open), textAlign = TextAlign.Center) }
                TextButton(
                    onClick = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } },
                    modifier = Modifier.fillMaxWidth().padding(top = Space.xs).heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.action_not_now)) }
                Text(
                    stringResource(R.string.telegram_invite_settings), Modifier.fillMaxWidth().padding(top = Space.xs),
                    style = type.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** El dibujo de la cabecera: globo con texto y cursor, entre una ola de fondo y otra delante. Decorativo. */
@Composable
private fun DraftOnTheTide() {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val back = lerp(cs.primaryContainer, cs.primary, if (dark) 0.2f else 0.33f)
    val front = if (dark) lerp(cs.primaryContainer, cs.surfaceContainerLow, 0.5f) else cs.primary
    val bubble = if (dark) cs.inverseSurface else cs.surfaceContainerLowest
    val ink = if (dark) cs.inverseOnSurface else cs.onSurface
    val caret = if (dark) cs.inversePrimary else cs.primary
    val transition = rememberInfiniteTransition(label = "draft")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "tide")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    fun swing() = sin(phase * 2 * PI).toFloat()

    // La altura la da el globo: con letra grande crece él y las olas siguen tapando su pie.
    Box(Modifier.fillMaxWidth().heightIn(min = 176.dp).background(cs.primaryContainer).clearAndSetSemantics {}) {
        Canvas(Modifier.matchParentSize()) { drawPath(tide(size.width, size.height, 54.dp.toPx(), 9.dp.toPx(), phase), back) }
        Text(
            stringResource(R.string.telegram_invite_draft),
            Modifier.padding(start = Space.xl, end = Space.xl, top = 44.dp, bottom = 10.dp)
                .graphicsLayer { translationY = 4.dp.toPx() * swing(); rotationZ = 1.3f * swing() }
                .background(bubble, RoundedCornerShape(20.dp, 20.dp, 20.dp, 5.dp))
                .widthIn(max = 264.dp)
                .padding(start = 18.dp, top = 14.dp, bottom = 50.dp, end = 18.dp)
                .drawBehind {
                    // Cursor al final de lo escrito; parpadea seis veces por vuelta de la marea.
                    val end = layout?.let { it.getCursorRect(it.layoutInput.text.length) } ?: return@drawBehind
                    if (phase * 6 % 1f < 0.5f) drawRect(caret, end.topLeft + Offset(2.dp.toPx(), 0f), Size(2.dp.toPx(), end.height))
                },
            style = MaterialTheme.typography.titleMedium, color = ink, onTextLayout = { layout = it },
        )
        Canvas(Modifier.matchParentSize()) { drawPath(tide(size.width, size.height, 34.dp.toPx(), 8.dp.toPx(), phase + 0.4f), front) }
    }
}

/** Ola que llena desde [level] px sobre el fondo; [phase] 0→1 da una vuelta completa sin salto. */
private fun tide(width: Float, height: Float, level: Float, amp: Float, phase: Float) = Path().apply {
    moveTo(0f, height)
    var x = 0f
    while (x <= width + 8f) {
        lineTo(x, height - level + amp * sin((x / width * 1.4f + phase) * 2 * PI).toFloat())
        x += 8f
    }
    lineTo(width + 8f, height)
    close()
}
