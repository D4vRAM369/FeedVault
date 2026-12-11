package com.d4vram.feedvault.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.StoreCapabilities
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.theme.FeedVaultText

/** Enlaces del autor. Sin parámetros de seguimiento: se abren tal cual en el navegador. */
private const val PROFILE_URL = "https://github.com/D4vRAM369"
private const val SOURCE_URL = "$PROFILE_URL/FeedVault"
private const val DONATE_URL = "https://www.buymeacoffee.com/D4vRAM369"

/** Bibliotecas comunes a los dos flavors, con su licencia; las de cada flavor, en StoreCapabilities. */
private val LIBRARIES = listOf(
    "AndroidX (Compose, Room, WorkManager, Lifecycle, Media3) · Apache 2.0",
    "Kotlin & kotlinx.coroutines · Apache 2.0",
    "OkHttp · Apache 2.0",
    "Jsoup · MIT",
    "Coil · Apache 2.0",
    "slimt (Bergamot engine) · GPL 2.0 or later",
    "ruy, SentencePiece · Apache 2.0",
    "Zstandard · BSD",
)

/** Acerca de: versión, licencia GPL y licencias de terceros (las OFL de las fuentes, desde assets). */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    /** Textos de assets/licenses: las fuentes (…-OFL.txt) y, el resto, con su título en la primera línea. */
    val licenses = remember {
        context.assets.list("licenses").orEmpty().sorted().map { name ->
            val text = context.assets.open("licenses/$name").bufferedReader().use { it.readText() }
            val base = name.removeSuffix(".txt")
            if (base.endsWith("-OFL")) base.replace('-', ' ') + " · SIL OFL 1.1" to text
            else text.substringBefore('\n') to text.substringAfter('\n').trimStart()
        }
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.about_version, appVersion(context)), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.about_developer).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.padding(top = 12.dp))
            AuthorLink()
            Text(stringResource(R.string.about_credits), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            // Traducción (D-050): motor y modelos de Mozilla (proyecto Bergamot); motor ligero de Offline Translator.
            Text(stringResource(R.string.about_translation_credits), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            ExternalLink(R.drawable.ic_code, stringResource(R.string.about_source), SOURCE_URL)
            if (StoreCapabilities.SHOW_DONATE) ExternalLink(R.drawable.ic_favorite, stringResource(R.string.about_donate), DONATE_URL)
            Text(stringResource(R.string.about_third_party).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.padding(top = 12.dp))
            val libraries = (LIBRARIES + StoreCapabilities.EXTRA_LIBRARIES).joinToString("\n") { "· $it" }
            val sections = listOf(stringResource(R.string.about_libraries) to libraries) + licenses
            sections.forEach { (title, text) ->
                val expanded = open == title
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = if (expanded) null else title },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FvIcon(if (expanded) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_arrow_drop_down, null, tint = cs.onSurfaceVariant)
                }
                // La primera es la lista de bibliotecas (texto normal); el resto, licencias de fuentes en monoespaciada (saltos fijos).
                if (expanded) Text(
                    text,
                    style = if (title != sections.first().first) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp) else MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** Fila que abre [url] en el navegador del sistema (no en un WebView): TalkBack la anuncia como botón «Se abre en el navegador». */
@Composable
private fun ExternalLink(icon: Int, label: String, url: String) {
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.about_opens_browser), role = Role.Button) { uri.openUri(url) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FvIcon(icon, null, tint = cs.primary)
        Text(label, style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
        FvIcon(R.drawable.ic_open_in_new, null, tint = cs.onSurfaceVariant, size = 18.dp)
    }
}

/** Nombre del autor con el logo de GitHub: abre su perfil en el navegador. */
@Composable
private fun AuthorLink() {
    val uri = LocalUriHandler.current
    Row(
        Modifier.heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.about_opens_browser), role = Role.Button) { uri.openUri(PROFILE_URL) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("D4vRAM369", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        FvIcon(R.drawable.ic_github, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
    }
}
