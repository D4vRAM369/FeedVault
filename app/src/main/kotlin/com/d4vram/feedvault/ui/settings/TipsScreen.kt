package com.d4vram.feedvault.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.BuildConfig
import com.d4vram.feedvault.R
import com.d4vram.feedvault.StoreCapabilities
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.theme.FeedVaultText
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Releases oficiales, mantenidas (comprobado 2026-12-04). El LSPatch original (LSPosed/LSPatch) está archivado. */
private const val ECLIPSE_URL = "https://github.com/somilkhan/Eclipse-2/releases/latest"
private const val LSPATCH_URL = "https://github.com/JingMatrix/LSPatch/releases/latest"
private const val REPO_URL = "https://github.com/D4vRAM369/FeedVault"

private val STORY_STEPS = listOf(
    R.string.tip_stories_step1, R.string.tip_stories_step2, R.string.tip_stories_step3, R.string.tip_stories_step4,
    R.string.tip_stories_step5, R.string.tip_stories_step6, R.string.tip_stories_step7,
)
private val COLLAB_STEPS = listOf(R.string.tip_collab_step1, R.string.tip_collab_step2, R.string.tip_collab_step3, R.string.tip_collab_step4)
private val FORMAT_LINES = listOf(R.string.tip_formats_zip, R.string.tip_formats_fvault, R.string.tip_formats_json, R.string.tip_formats_csv)

private val STORY_WARNINGS = listOf(R.string.tip_stories_warn_terms, R.string.tip_stories_warn_reinstall, R.string.tip_stories_warn_updates)

/** ¿Es una historia de Instagram? Para el enlace «¿Cómo guardar historias completas?» del lector. */
fun isInstagramStory(canonicalUrl: String): Boolean {
    val u = canonicalUrl.toHttpUrlOrNull() ?: return false
    return (u.host == "instagram.com" || u.host.endsWith(".instagram.com")) && u.pathSegments.firstOrNull() == "stories"
}

/**
 * Consejos: trucos para guardar más con otras apps. El de las historias de Instagram (parchear Instagram con
 * LSPatch + Eclipse 2) solo en fdroid: en Play podría chocar con sus políticas (D-024).
 */
@Composable
fun TipsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.tips_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (BuildConfig.SELF_UPDATE) TipCard(R.drawable.ic_download, R.string.tip_update_title) {
                Text(stringResource(R.string.onboarding_update_body), style = MaterialTheme.typography.bodyMedium)
                Link(R.string.tip_update_link, REPO_URL, R.drawable.ic_github)
            }
            if (StoreCapabilities.SHOW_STORY_TIP) StoriesTip()
            TipCard(R.drawable.ic_ink_highlighter, R.string.highlights_title) {
                Text(stringResource(R.string.tip_highlights_body), style = MaterialTheme.typography.bodyMedium)
            }
            TipCard(R.drawable.ic_history, R.string.rescue_title) {
                Text(stringResource(R.string.tip_rescue_body), style = MaterialTheme.typography.bodyMedium)
            }
            TipCard(R.drawable.ic_share, R.string.tip_files_title) {
                Text(stringResource(R.string.tip_files_body), style = MaterialTheme.typography.bodyMedium)
            }
            TipCard(R.drawable.ic_touch_app, R.string.tip_bulk_title) {
                Text(stringResource(R.string.tip_bulk_body), style = MaterialTheme.typography.bodyMedium)
            }
            CollabTip()
            TipCard(R.drawable.ic_folder_open, R.string.tip_formats_title) {
                FORMAT_LINES.forEach { Text("· " + stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            }
            TipCard(R.drawable.ic_shield_lock, R.string.tip_password_title) {
                Text(stringResource(R.string.tip_password_body), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StoriesTip() = TipCard(R.drawable.ic_lightbulb, R.string.tip_stories_title) {
    val cs = MaterialTheme.colorScheme
    Text(stringResource(R.string.tip_stories_intro), style = MaterialTheme.typography.bodyMedium)

    // Avisos antes de los pasos: quien siga leyendo ya sabe lo que arriesga.
    Column(
        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FvIcon(R.drawable.ic_priority_high, null, tint = cs.error, size = 20.dp)
            Text(stringResource(R.string.tip_stories_warn_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        }
        STORY_WARNINGS.forEach { Text("· " + stringResource(it), style = FeedVaultText.meta, color = cs.onSurfaceVariant) }
    }

    Text(stringResource(R.string.tip_steps).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.semantics { heading() })
    STORY_STEPS.forEachIndexed { i, step -> Step(i + 1, stringResource(step)) }

    Column {
        Link(R.string.tip_stories_link_eclipse, ECLIPSE_URL)
        Link(R.string.tip_stories_link_lspatch, LSPATCH_URL)
    }
    Text(stringResource(R.string.tip_stories_alt), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
}

/** Listas colaborativas: exportar una categoría, que un amigo la amplíe y reimportarla (solo entra lo nuevo). */
@Composable
private fun CollabTip() = TipCard(R.drawable.ic_call_merge, R.string.tip_collab_title) {
    val cs = MaterialTheme.colorScheme
    Text(stringResource(R.string.tip_collab_intro), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.tip_steps).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.semantics { heading() })
    COLLAB_STEPS.forEachIndexed { i, step -> Step(i + 1, stringResource(step)) }
}

/** Tarjeta de un consejo: disco con icono, título y contenido. */
@Composable
private fun TipCard(@DrawableRes icon: Int, @StringRes title: Int, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(cs.surfaceContainerLow, MaterialTheme.shapes.large).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                FvIcon(icon, null, tint = cs.onPrimaryContainer, size = 22.dp)
            }
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        }
        content()
    }
}

/** Paso numerado. TalkBack lo lee entero («3. En LSPatch…»): número y texto van fusionados. */
@Composable
private fun Step(number: Int, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 3.dp))
    }
}

/** Enlace a una release oficial; se abre en el navegador del sistema. */
@Composable
private fun Link(@StringRes label: Int, url: String, @DrawableRes icon: Int = R.drawable.ic_download) {
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.about_opens_browser), role = Role.Button) { uri.openUri(url) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FvIcon(icon, null, tint = cs.primary)
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
        FvIcon(R.drawable.ic_open_in_new, null, tint = cs.onSurfaceVariant, size = 18.dp)
    }
}
