package com.d4vram.feedvault.ui.onboarding

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Spacer
import kotlinx.coroutines.delay
import kotlin.math.PI
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.sin
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import com.d4vram.feedvault.BuildConfig
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.components.CategoryTab
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.VaultGlyph
import com.d4vram.feedvault.ui.theme.CategoryHue
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.categoryColors
import kotlinx.coroutines.launch

private val STEPS = listOf(
    R.string.onboarding_1_title to R.string.onboarding_1_body,
    R.string.onboarding_2_title to R.string.onboarding_2_body,
    R.string.onboarding_3_title to R.string.onboarding_3_body,
    R.string.onboarding_4_title to R.string.onboarding_4_body,
)

/** Página del actualizador propio (v1.5.0, D-047): solo en la build de GitHub, que es la que lo trae. */
private val UPDATE_STEP = R.string.onboarding_update_title to R.string.onboarding_update_body

/** Guardar artículos y blogs (2.0): artículo completo y portadas, con la pulsación larga para guardar una noticia. */
private val WEB_STEP = R.string.onboarding_web_title to R.string.onboarding_web_body

/** Rescatado (D-074): la página trae el interruptor, que viene apagado. */
private val RESCUE_STEP = R.string.onboarding_rescue_title to R.string.onboarding_rescue_body
private val HIGHLIGHT_STEP = R.string.onboarding_highlights_title to R.string.onboarding_highlights_body

/** Traducir en el móvil (D-050): la última página, en todas las builds. */
private val TRANSLATE_STEP = R.string.onboarding_translate_title to R.string.onboarding_translate_body

/**
 * Introducción de cuatro pasos: compartir, Marea, privacidad y ordenar/copia (+ el actualizador en la build de GitHub).
 * Con [updaterOnly], [translationOnly] o [webOnly], solo esa página: la ve una vez quien ya hizo la introducción y actualiza.
 * [onDone] tanto al acabar como al saltar.
 */
@Composable
fun OnboardingScreen(
    onDone: () -> Unit, updaterOnly: Boolean = false, translationOnly: Boolean = false, webOnly: Boolean = false,
    rescueOnly: Boolean = false, settings: com.d4vram.feedvault.AppSettings? = null, highlightsOnly: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val single = updaterOnly || translationOnly || webOnly || rescueOnly || highlightsOnly
    val steps = when {
        updaterOnly -> listOf(UPDATE_STEP)
        translationOnly -> listOf(TRANSLATE_STEP)
        webOnly -> listOf(WEB_STEP)
        rescueOnly -> listOf(RESCUE_STEP)
        highlightsOnly -> listOf(HIGHLIGHT_STEP)
        BuildConfig.SELF_UPDATE -> STEPS + WEB_STEP + RESCUE_STEP + HIGHLIGHT_STEP + UPDATE_STEP + TRANSLATE_STEP
        else -> STEPS + WEB_STEP + RESCUE_STEP + HIGHLIGHT_STEP + TRANSLATE_STEP
    }
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == steps.lastIndex
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (!single) TextButton(onClick = onDone) { Text(stringResource(R.string.onboarding_skip)) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    // Solo se anima la página visible: las de al lado se quedan quietas (batería).
                    val active = pager.currentPage == page
                    if (steps[page] == UPDATE_STEP) UpdateIllustration(active) else if (steps[page] == TRANSLATE_STEP) TranslateIllustration(active)
                    else if (steps[page] == WEB_STEP) WebIllustration(active)
                    else if (steps[page] == RESCUE_STEP) RescueIllustration(settings)
                    else if (steps[page] == HIGHLIGHT_STEP) HighlightIllustration() else when (page) {
                        0 -> ShareIllustration(active)
                        1 -> TideIllustration(active)
                        2 -> PrivacyIllustration(active)
                        else -> OrganizeIllustration(active)
                    }
                }
                Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(steps[page].first), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(steps[page].second), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, modifier = Modifier.heightIn(min = 72.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(88.dp).padding(start = 28.dp, end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val step = stringResource(R.string.onboarding_step, pager.currentPage + 1, steps.size)
            Row(Modifier.weight(1f).semantics { contentDescription = step }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (steps.size > 1) repeat(steps.size) { i ->
                    val w by animateDpAsState(if (i == pager.currentPage) 24.dp else 8.dp, label = "dot")
                    Box(Modifier.width(w).height(8.dp).background(if (i == pager.currentPage) cs.primary else cs.outlineVariant, CircleShape))
                }
            }
            Button(onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, modifier = Modifier.height(48.dp)) {
                Text(stringResource(if (single) R.string.onboarding_update_done else if (last) R.string.onboarding_start else R.string.onboarding_next))
                FvIcon(R.drawable.ic_arrow_forward, null, size = 20.dp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Fase 0→1 que se repite cada [periodMs] mientras [active]; parada en 0 si no. */
@Composable
private fun loopPhase(active: Boolean, periodMs: Int): Float {
    if (!active) return 0f
    val transition = rememberInfiniteTransition(label = "loop")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "phase")
    return phase
}

/** Hoja de compartir del sistema con FeedVault resaltado: un anillo «late» sobre él y aparece «Guardado». */
@Composable
private fun ShareIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val phase = loopPhase(active, 2000)
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().alpha(0.6f).background(cs.surfaceContainerLow, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(28.dp).background(cs.surfaceContainerHighest, CircleShape))
                Box(Modifier.width(110.dp).height(10.dp).background(cs.surfaceContainerHighest, CircleShape))
            }
            Box(Modifier.fillMaxWidth().height(10.dp).background(cs.surfaceContainerHigh, CircleShape))
            Box(Modifier.fillMaxWidth(0.7f).height(10.dp).background(cs.surfaceContainerHigh, CircleShape))
        }
        Column(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh, RoundedCornerShape(28.dp)).padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(32.dp).height(4.dp).background(cs.outline, CircleShape))
            Text(stringResource(R.string.onboarding_share), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                ShareTarget(R.drawable.ic_link, stringResource(R.string.onboarding_copy_link))
                ShareTarget(R.drawable.ic_chat_bubble, stringResource(R.string.onboarding_messages))
                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        // Anillo que crece y se desvanece: «toca aquí».
                        Box(Modifier.size(52.dp).scale(1f + 0.4f * phase).alpha(if (active) 1f - phase else 0f).border(2.dp, cs.primary, RoundedCornerShape(18.dp)))
                        Box(
                            Modifier.size(52.dp).border(2.dp, cs.primary, RoundedCornerShape(18.dp)).padding(4.dp)
                                .background(cs.primaryContainer, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) { VaultGlyph(Modifier.size(30.dp), color = cs.onPrimaryContainer) }
                    }
                    ShareLabel(stringResource(R.string.app_name), cs.onSurface)
                }
                ShareTarget(R.drawable.ic_more_horiz, stringResource(R.string.onboarding_more))
            }
        }
        // «Guardado en FeedVault» en la segunda mitad de cada latido, como el aviso real.
        Row(
            Modifier.align(Alignment.CenterHorizontally).alpha(if (phase > 0.5f) 1f else 0f)
                .background(cs.inverseSurface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FvIcon(R.drawable.ic_check, null, tint = cs.inversePrimary, size = 18.dp)
            Text(stringResource(R.string.share_saved), style = MaterialTheme.typography.labelLarge, color = cs.inverseOnSurface)
        }
    }
}

@Composable
private fun ShareTarget(icon: Int, label: String) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(52.dp).background(cs.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) { FvIcon(icon, null, size = 22.dp) }
        ShareLabel(label, cs.onSurfaceVariant)
    }
}

/**
 * One line that shrinks to fit 64 dp. Es parte de un dibujo (la hoja de Compartir de mentira): no crece con la letra
 * del sistema. Con ×1,5 incluso el mínimo de 7 sp pasaba a 10,5 y «Copiar enlace» se cortaba en «Copiar enla».
 */
@Composable
private fun ShareLabel(text: String, color: Color) {
    val style = MaterialTheme.typography.labelSmall
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1f)) {
        Text(
            text, style = style, color = color, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
        )
    }
}

/** El sello y las tres promesas. */
@Composable
private fun PrivacyIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val breath = sin(loopPhase(active, 3200) * 2 * PI).toFloat()
    // Las promesas entran una a una al llegar a la página; si se vuelve, se repite.
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        shown = if (active) 0 else 3
        if (active) repeat(3) { delay(220); shown++ }
    }
    Column(Modifier.width(320.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(152.dp).scale(1f + 0.03f * breath).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            VaultGlyph(Modifier.size(96.dp), color = cs.onPrimaryContainer, strokeWidth = 3f)
        }
        Column(Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(vertical = 4.dp)) {
            listOf(
                Triple(R.drawable.ic_no_accounts, R.string.onboarding_no_account, R.string.onboarding_no_account_body),
                Triple(R.drawable.ic_cloud_off, R.string.onboarding_no_server, R.string.onboarding_no_server_body),
                Triple(R.drawable.ic_visibility_off, R.string.onboarding_no_tracking, R.string.onboarding_no_tracking_body),
            ).forEachIndexed { i, (icon, title, body) ->
                // Se reserva el alto aunque aún no se vea: así la tarjeta no da saltos.
                Box(Modifier.heightIn(min = 64.dp)) {
                    androidx.compose.animation.AnimatedVisibility(visible = i < shown, enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 3 }) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            FvIcon(icon, null, tint = cs.primary)
                            Column {
                                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(body), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Marea: un guardado olvidado sube desde el agua con su etiqueta de aniversario; otros esperan medio hundidos.
 * Al llegar a la página la tarjeta emerge una vez; después flota y las olas siguen meciéndose.
 */
@Composable
private fun TideIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val tide = categoryColors(CategoryHue.Tide)
    val phase = loopPhase(active, 4000)
    val bob = sin(phase * 2 * PI).toFloat()
    // 1 = bajo el agua, 0 = arriba. Quieta arriba si la página no está visible.
    val rise = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) { rise.snapTo(1f); rise.animateTo(0f, tween(1100, easing = FastOutSlowInEasing)) } else rise.snapTo(0f)
    }
    Box(Modifier.size(width = 320.dp, height = 280.dp).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerLow)) {
        // Guardados olvidados, medio hundidos: asoman entre las olas.
        listOf(CategoryHue.Amber to 20.dp, CategoryHue.Lagoon to 204.dp).forEachIndexed { i, (hue, x) ->
            val c = categoryColors(hue)
            Box(
                Modifier.offset(x = x, y = (218 + 5 * sin((phase + i * 0.4f) * 2 * PI)).dp).size(96.dp, 64.dp)
                    .background(Brush.verticalGradient(listOf(c.mediaTop, c.mediaBottom)), RoundedCornerShape(14.dp)),
            )
        }
        // La tarjeta que trae la marea.
        Column(
            Modifier.align(Alignment.TopCenter).offset(y = 18.dp + 220.dp * rise.value + (4 * bob).dp).width(248.dp)
                .background(cs.surfaceContainerHighest, RoundedCornerShape(20.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryTab(CategoryHue.Tide)
                Text(stringResource(R.string.onboarding_cat_1).uppercase(), style = MaterialTheme.typography.labelSmall, color = tide.ink)
            }
            Box(Modifier.fillMaxWidth().height(56.dp).background(Brush.verticalGradient(listOf(tide.mediaTop, tide.mediaBottom)), RoundedCornerShape(12.dp)))
            Text(stringResource(R.string.onboarding_tide_ago), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.onboarding_tide_anniversary), style = MaterialTheme.typography.labelMedium, color = cs.onTertiaryContainer,
                modifier = Modifier.background(cs.tertiaryContainer, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // Dos olas desfasadas por delante: tapan el pie de la tarjeta mientras sube.
        Canvas(Modifier.fillMaxSize()) {
            fun wave(level: Float, amp: Float, shift: Float, fill: Color, crest: Color) {
                val y0 = size.height * level
                val line = Path()
                var x = 0f
                while (x <= size.width + 8f) {
                    val y = y0 + amp * sin((x / size.width * 1.5f + shift) * 2 * PI).toFloat()
                    if (x == 0f) line.moveTo(x, y) else line.lineTo(x, y)
                    x += 8f
                }
                val body = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(body, fill)
                // La cresta, más clara: da forma a la ola también en modo oscuro.
                drawPath(line, crest, style = Stroke(width = 2.dp.toPx()))
            }
            wave(0.80f, 8.dp.toPx(), phase, tide.mediaTop.copy(alpha = 0.75f), tide.ink.copy(alpha = 0.5f))
            wave(0.88f, 6.dp.toPx(), phase + 0.35f, tide.mediaBottom, tide.ink.copy(alpha = 0.3f))
        }
    }
}

/** GitHub consultado → aviso de versión nueva que se descarga e instala sola (bucle de 3,2 s). */
@Composable
private fun UpdateIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val progress = loopPhase(active, 3200)
    val found = progress > 0.3f
    val download = ((progress - 0.3f) / 0.5f).coerceIn(0f, 1f)
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp).background(cs.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
                FvIcon(R.drawable.ic_github, null, tint = cs.onSurface, size = 22.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.onboarding_update_repo), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.onboarding_update_checking), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        Row(
            Modifier.fillMaxWidth().alpha(if (found) 1f else 0f).background(cs.primaryContainer, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FvIcon(if (download >= 1f) R.drawable.ic_check else R.drawable.ic_download, null, tint = cs.onPrimaryContainer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.onboarding_update_found), style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer)
                LinearProgressIndicator(progress = { download }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** La misma frase en varios idiomas: la ilustración de traducir va saltando de uno a otro. */
private val TRANSLATE_SAMPLES = listOf(
    "fr" to "La marée te ramène ce que tu as gardé.",
    "en" to "The tide brings back what you saved.",
    "de" to "Die Flut bringt zurück, was du gespeichert hast.",
    "it" to "La marea ti riporta ciò che hai salvato.",
    "pt" to "A maré traz de volta o que você guardou.",
    "ja" to "潮が、保存したものを運んでくる。",
    "es" to "La marea te devuelve lo que guardaste.",
)

/**
 * Un post en otro idioma que se traduce dentro del móvil: cada 2 s pasa de original a traducido y, después,
 * al siguiente idioma (francés, inglés, alemán…; nunca el de la interfaz). Con la insignia «En este móvil».
 */
@Composable
private fun TranslateIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val samples = remember(locale) { TRANSLATE_SAMPLES.filter { it.first != locale.language } }
    var step by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(active) {
        while (active) { kotlinx.coroutines.delay(2000); step++ }
    }
    val translated = step % 2 == 1
    val (code, original) = samples[(step / 2) % samples.size]
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(
            Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FvIcon(R.drawable.ic_translate, null, tint = cs.primary, size = 18.dp)
                Text(
                    if (translated) stringResource(R.string.onboarding_translate_translated)
                    else stringResource(R.string.onboarding_translate_original, com.d4vram.feedvault.translate.Languages.displayName(code, locale)),
                    style = MaterialTheme.typography.labelLarge, color = cs.primary,
                )
            }
            androidx.compose.animation.Crossfade(if (translated) null else original, label = "translate") { text ->
                Text(
                    text ?: stringResource(R.string.onboarding_translate_sample_translated),
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.heightIn(min = 56.dp),
                )
            }
        }
        Row(
            Modifier.background(cs.primaryContainer, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FvIcon(R.drawable.ic_shield_lock, null, tint = cs.onPrimaryContainer, size = 20.dp)
            Text(stringResource(R.string.onboarding_translate_badge), style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer)
        }
    }
}

/** Una tarjeta que cambia de categoría y gana etiquetas, y una copia .zip que se completa. */
@Composable
private fun OrganizeIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val progress = loopPhase(active, 2800)
    // Cada 1,4 s, la siguiente categoría (color y nombre a la vez).
    val step by produceState(0, active) { while (active) { delay(1400); value++ } }
    val categories = listOf(
        CategoryHue.Tide to R.string.onboarding_cat_1,
        CategoryHue.Amber to R.string.onboarding_cat_2,
        CategoryHue.Lagoon to R.string.onboarding_cat_3,
    )
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(
            Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Crossfade(categories[step % categories.size], label = "category") { (hue, name) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryTab(hue)
                    Text(stringResource(name).uppercase(), style = MaterialTheme.typography.labelSmall, color = categoryColors(hue).ink)
                }
            }
            Text(stringResource(R.string.onboarding_card_2), style = FeedVaultText.mareaTextWithMedia.copy(fontSize = FeedVaultText.mareaTextWithMedia.fontSize * 0.85f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.onboarding_tag_1, R.string.onboarding_tag_2).forEachIndexed { i, tag ->
                    // La segunda etiqueta aparece y desaparece: «añade las que quieras».
                    Row(
                        Modifier.alpha(if (i == 0 || step % 2 == 1) 1f else 0f)
                            .background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FvIcon(R.drawable.ic_sell, null, tint = cs.onSurfaceVariant, size = 14.dp)
                        Text(stringResource(tag), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(cs.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FvIcon(if (progress > 0.85f) R.drawable.ic_check else R.drawable.ic_upload, null, tint = cs.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.onboarding_backup_file), style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { (progress / 0.85f).coerceAtMost(1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Una portada guardada: tres titulares (barras) con ↗. Cada 1,6 s se «mantiene pulsado» el segundo y aparece debajo
 * «Guardar en FeedVault», como en el lector.
 */
@Composable
private fun WebIllustration(active: Boolean) {
    val cs = MaterialTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(active) {
        pressed = false
        while (active) { kotlinx.coroutines.delay(1600); pressed = !pressed }
    }
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().background(cs.secondaryContainer, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FvIcon(R.drawable.ic_news, null, tint = cs.onSecondaryContainer, size = 20.dp)
            Text(stringResource(R.string.onboarding_web_label), style = MaterialTheme.typography.labelLarge, color = cs.onSecondaryContainer)
        }
        Column(Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 8.dp)) {
            listOf(0.9f, 0.75f, 0.85f).forEachIndexed { i, width ->
                if (i > 0) androidx.compose.material3.HorizontalDivider(color = cs.outlineVariant)
                val highlighted = i == 1 && pressed
                Row(
                    Modifier.fillMaxWidth().background(if (highlighted) cs.primaryContainer else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(vertical = 14.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth(width).height(10.dp).background(cs.primary.copy(alpha = 0.7f), CircleShape))
                        Box(Modifier.fillMaxWidth(width * 0.7f).height(8.dp).background(cs.surfaceContainerHighest, CircleShape))
                    }
                    Spacer(Modifier.width(12.dp))
                    FvIcon(R.drawable.ic_open_in_new, null, tint = cs.primary, size = 18.dp)
                }
                if (i == 1) androidx.compose.animation.AnimatedVisibility(pressed) {
                    Row(
                        Modifier.padding(bottom = 8.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FvIcon(R.drawable.ic_download, null, tint = cs.onSurface, size = 18.dp)
                        Text(stringResource(R.string.reader_front_page_save), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/** El sello tal como sale en el lector y, debajo, el interruptor de «Comprobar al abrir» (apagado por defecto). */
@Composable
private fun HighlightIllustration() {
    val cs = MaterialTheme.colorScheme
    val sample = stringResource(R.string.onboarding_highlights_sample)
    val phrase = stringResource(R.string.onboarding_highlights_phrase)
    val start = sample.indexOf(phrase).coerceAtLeast(0)
    val demo = com.d4vram.feedvault.data.Highlight(id = -1, postId = -1, quote = phrase, color = 0, createdAt = 0)
    Column(Modifier.width(320.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // La barra de colores del lector, tal cual (sin acciones: es un dibujo).
        Row(
            Modifier.background(cs.inverseSurface, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(com.d4vram.feedvault.ui.theme.HighlightColors.COUNT) {
                Box(Modifier.size(22.dp).background(com.d4vram.feedvault.ui.theme.HighlightColors.dot(it), androidx.compose.foundation.shape.CircleShape))
            }
        }
        Box(Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(20.dp)) {
            com.d4vram.feedvault.ui.reader.MarkedText(
                androidx.compose.ui.text.AnnotatedString(sample), MaterialTheme.typography.bodyLarge,
                marks = listOf(start until start + phrase.length to demo), onTap = {}, positions = null,
            )
        }
    }
}

@Composable
private fun RescueIllustration(settings: com.d4vram.feedvault.AppSettings?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        com.d4vram.feedvault.ui.components.RescuedSeal(com.d4vram.feedvault.model.Network.X, System.currentTimeMillis())
        if (settings != null) {
            val rescue by settings.rescue.collectAsStateWithLifecycle()
            Row(
                Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp))
                    .toggleable(rescue.onOpen, role = androidx.compose.ui.semantics.Role.Switch) { settings.setRescue(rescue.copy(onOpen = it)) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.settings_rescue_on_open), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = rescue.onOpen, onCheckedChange = null)
            }
        }
    }
}
