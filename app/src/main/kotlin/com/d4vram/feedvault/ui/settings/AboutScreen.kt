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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.theme.FeedVaultText

/** Bibliotecas que van dentro del APK (todas Apache-2.0). */
private val LIBRARIES = listOf(
    "AndroidX (Compose, Room, WorkManager, Lifecycle, Media3)",
    "Kotlin & kotlinx.coroutines",
    "OkHttp",
    "Jsoup (MIT)",
    "Coil",
)

/** Acerca de: versión, licencia GPL y licencias de terceros (las OFL de las fuentes, desde assets). */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val fonts = remember {
        context.assets.list("licenses").orEmpty().sorted().map { name ->
            name.removeSuffix(".txt") to context.assets.open("licenses/$name").bufferedReader().use { it.readText() }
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
            Text(stringResource(R.string.about_third_party).uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.padding(top = 12.dp))
            Text(LIBRARIES.joinToString("\n") { "· $it" } + "\n" + stringResource(R.string.about_apache), style = MaterialTheme.typography.bodyMedium)
            fonts.forEach { (name, text) ->
                val expanded = open == name
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = if (expanded) null else name },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name.replace('-', ' ') + " · SIL OFL 1.1", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FvIcon(if (expanded) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_arrow_drop_down, null, tint = cs.onSurfaceVariant)
                }
                if (expanded) Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), color = cs.onSurfaceVariant)
            }
        }
    }
}
