package com.d4vram.feedvault.ui.onboarding

import androidx.compose.animation.core.animateDpAsState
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
)

/** Introducción de tres pasos: compartir, privacidad y Marea. [onDone] tanto al acabar como al saltar. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val pager = rememberPagerState { STEPS.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == STEPS.lastIndex
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text(stringResource(R.string.onboarding_skip)) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    when (page) {
                        0 -> ShareIllustration()
                        1 -> PrivacyIllustration()
                        else -> TideIllustration()
                    }
                }
                Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(STEPS[page].first), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(STEPS[page].second), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, modifier = Modifier.heightIn(min = 72.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(88.dp).padding(start = 28.dp, end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val step = stringResource(R.string.onboarding_step, pager.currentPage + 1, STEPS.size)
            Row(Modifier.weight(1f).semantics { contentDescription = step }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(STEPS.size) { i ->
                    val w by animateDpAsState(if (i == pager.currentPage) 24.dp else 8.dp, label = "dot")
                    Box(Modifier.width(w).height(8.dp).background(if (i == pager.currentPage) cs.primary else cs.outlineVariant, CircleShape))
                }
            }
            Button(onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, modifier = Modifier.height(48.dp)) {
                Text(stringResource(if (last) R.string.onboarding_start else R.string.onboarding_next))
                FvIcon(R.drawable.ic_arrow_forward, null, size = 20.dp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Hoja de compartir del sistema con FeedVault resaltado. */
@Composable
private fun ShareIllustration() {
    val cs = MaterialTheme.colorScheme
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
                    Box(
                        Modifier.size(52.dp).border(2.dp, cs.primary, RoundedCornerShape(18.dp)).padding(4.dp)
                            .background(cs.primaryContainer, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) { VaultGlyph(Modifier.size(30.dp), color = cs.onPrimaryContainer) }
                    ShareLabel(stringResource(R.string.app_name), cs.onSurface)
                }
                ShareTarget(R.drawable.ic_more_horiz, stringResource(R.string.onboarding_more))
            }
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

/** One line that shrinks to fit 64 dp, so large font scales never break a word in half. */
@Composable
private fun ShareLabel(text: String, color: Color) {
    val style = MaterialTheme.typography.labelSmall
    Text(
        text, style = style, color = color, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
    )
}

/** El sello y las tres promesas. */
@Composable
private fun PrivacyIllustration() {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.width(320.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(152.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            VaultGlyph(Modifier.size(96.dp), color = cs.onPrimaryContainer, strokeWidth = 3f)
        }
        Column(Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(vertical = 4.dp)) {
            listOf(
                Triple(R.drawable.ic_no_accounts, R.string.onboarding_no_account, R.string.onboarding_no_account_body),
                Triple(R.drawable.ic_cloud_off, R.string.onboarding_no_server, R.string.onboarding_no_server_body),
                Triple(R.drawable.ic_visibility_off, R.string.onboarding_no_tracking, R.string.onboarding_no_tracking_body),
            ).forEach { (icon, title, body) ->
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

/** Tres tarjetas apiladas, la de delante con el aniversario. */
@Composable
private fun TideIllustration() {
    val cs = MaterialTheme.colorScheme
    val cards = listOf(
        Triple(CategoryHue.Lagoon, R.string.onboarding_card_3, R.string.onboarding_card_3_when),
        Triple(CategoryHue.Amber, R.string.onboarding_card_2, R.string.onboarding_card_2_when),
        Triple(CategoryHue.Tide, R.string.onboarding_card_1, R.string.onboarding_card_1_when),
    )
    Box(Modifier.size(300.dp)) {
        cards.forEachIndexed { i, (hue, text, whenRes) ->
            val front = i == cards.lastIndex
            val colors = categoryColors(hue)
            Column(
                Modifier.fillMaxWidth().offset(y = listOf(0, 40, 96)[i].dp).scale(listOf(0.88f, 0.94f, 1f)[i]).alpha(listOf(0.45f, 0.7f, 1f)[i])
                    .background(cs.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryTab(hue)
                    Text(stringResource(listOf(R.string.onboarding_cat_3, R.string.onboarding_cat_2, R.string.onboarding_cat_1)[i]).uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.ink)
                }
                Text(stringResource(text), style = FeedVaultText.mareaTextWithMedia.copy(fontSize = FeedVaultText.mareaTextWithMedia.fontSize * 0.85f))
                Text(
                    stringResource(whenRes), style = MaterialTheme.typography.labelMedium,
                    color = if (front) cs.onTertiaryContainer else cs.onSurfaceVariant,
                    modifier = Modifier.background(if (front) cs.tertiaryContainer else cs.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
