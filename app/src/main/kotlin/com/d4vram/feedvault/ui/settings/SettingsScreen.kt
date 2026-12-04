package com.d4vram.feedvault.ui.settings

import android.os.Build
import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ThemeMode
import com.d4vram.feedvault.ui.components.Dot
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.theme.FeedVaultText

/**
 * Ajustes. Funciona: tema, color dinámico, almacenamiento real y accesos. Lo que aún no tiene motor
 * (copias, vídeo, Wi‑Fi, calidad, recordatorio) se ve pero desactivado, con «Próximamente».
 */
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit, onCategories: () -> Unit, onIntro: () -> Unit, onAbout: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val settings = container.settings
    val appearance by settings.appearance.collectAsStateWithLifecycle()
    val saves by container.postDao.observeCount().collectAsStateWithLifecycle(0)
    val categories by container.postDao.observeCategories().collectAsStateWithLifecycle(emptyList())
    val tags by container.postDao.observeTags().collectAsStateWithLifecycle(emptyList())
    val storage by produceState<com.d4vram.feedvault.data.StorageBreakdown?>(null, saves) {
        value = container.vaultRepository.storage(context.getDatabasePath("feedvault.db"))
    }
    val soon = stringResource(R.string.settings_soon)

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            SectionLabel(R.string.settings_appearance, top = 16.dp)
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                val modes = listOf(ThemeMode.SYSTEM to R.string.settings_theme_system, ThemeMode.LIGHT to R.string.settings_theme_light, ThemeMode.DARK to R.string.settings_theme_dark)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = appearance.theme == mode,
                            onClick = { settings.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(stringResource(label)) }
                    }
                }
            }
            val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            SwitchRow(
                R.string.settings_dynamic, if (dynamicSupported) stringResource(R.string.settings_dynamic_body) else stringResource(R.string.settings_dynamic_unsupported),
                checked = appearance.dynamicColor && dynamicSupported, enabled = dynamicSupported, onChange = settings::setDynamicColor,
            )

            SectionLabel(R.string.settings_media)
            SwitchRow(R.string.settings_videos, soon, checked = true, enabled = false) {}
            SwitchRow(R.string.settings_wifi, soon, checked = false, enabled = false) {}
            NavRow(null, stringResource(R.string.settings_quality), soon, enabled = false, trailing = "720p") {}

            SectionLabel(R.string.nav_marea)
            SwitchRow(R.string.settings_reminder, soon, checked = false, enabled = false) {}

            SectionLabel(R.string.settings_storage)
            StorageBlock(storage, saves)
            NavRow(R.drawable.ic_upload, stringResource(R.string.settings_export), soon, enabled = false) {}
            NavRow(R.drawable.ic_download, stringResource(R.string.settings_import), soon, enabled = false) {}
            NavRow(
                R.drawable.ic_folder_open, stringResource(R.string.categories_title),
                pluralStringResource(R.plurals.settings_categories_count, categories.size, categories.size) + " · " +
                    pluralStringResource(R.plurals.settings_tags_count, tags.size, tags.size),
                onClick = onCategories,
            )
            NavRow(R.drawable.ic_waving_hand, stringResource(R.string.settings_intro), stringResource(R.string.settings_intro_body), onClick = onIntro)
            NavRow(R.drawable.ic_code, stringResource(R.string.about_title), stringResource(R.string.settings_about_body, appVersion(context)), onClick = onAbout)

            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FvIcon(R.drawable.ic_shield_lock, null, tint = cs.primary, size = 22.dp)
                Text(stringResource(R.string.settings_privacy), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            }
        }
    }
}

fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

@Composable
private fun SectionLabel(label: Int, top: androidx.compose.ui.unit.Dp = 20.dp) = Text(
    stringResource(label).uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = top, bottom = 8.dp),
)

@Composable
private fun SwitchRow(title: Int, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(body, style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun NavRow(@DrawableRes icon: Int?, title: String, body: String, enabled: Boolean = true, trailing: String? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        icon?.let { FvIcon(it, null, tint = cs.onSurfaceVariant, size = 22.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        trailing?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = cs.primary) }
    }
}

/** Total, barra proporcional y leyenda. Con todo a 0, la barra queda en gris. */
@Composable
private fun StorageBlock(storage: com.d4vram.feedvault.data.StorageBreakdown?, saves: Int) {
    val cs = MaterialTheme.colorScheme
    val s = storage ?: com.d4vram.feedvault.data.StorageBreakdown(0, 0, 0)
    val parts = listOf(
        Triple(R.string.settings_storage_images, s.images, cs.primary),
        Triple(R.string.settings_storage_video, s.video, cs.tertiary),
        Triple(R.string.settings_storage_text, s.text, cs.outline),
    )
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(formatBytes(s.total), style = MaterialTheme.typography.headlineSmall)
            Text(pluralStringResource(R.plurals.settings_saves, saves, saves), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().height(10.dp).background(Color.Transparent, RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (s.total == 0L) {
                Box(Modifier.weight(1f).fillMaxSize().background(cs.outlineVariant, RoundedCornerShape(5.dp)))
            } else {
                val visible = parts.filter { it.second > 0 }
                visible.forEachIndexed { i, (_, bytes, color) ->
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) 5.dp else 0.dp, bottomStart = if (i == 0) 5.dp else 0.dp,
                        topEnd = if (i == visible.lastIndex) 5.dp else 0.dp, bottomEnd = if (i == visible.lastIndex) 5.dp else 0.dp,
                    )
                    Box(Modifier.weight(bytes.toFloat().coerceAtLeast(1f)).fillMaxSize().background(color, shape))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            parts.forEach { (label, bytes, color) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dot(color)
                    Text(stringResource(label, formatBytes(bytes)), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

