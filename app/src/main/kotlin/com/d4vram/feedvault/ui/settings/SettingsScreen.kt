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
import android.content.ComponentName
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.saveable.rememberSaveable
import com.d4vram.feedvault.NoteFont
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.extract.UpdateOutcome
import com.d4vram.feedvault.extract.VideoTool
import com.d4vram.feedvault.save.PreparedBackup
import com.d4vram.feedvault.ui.format.formatDate
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ThemeMode
import com.d4vram.feedvault.ui.components.Dot
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.formatBytes
import com.d4vram.feedvault.ui.theme.FeedVaultText

/**
 * Ajustes. Funciona: tema, color dinámico, almacenamiento real, copias y accesos. Lo que aún no tiene motor
 * (vídeo, Wi‑Fi, calidad, recordatorio) se ve pero desactivado, con «Próximamente».
 */
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit, onCategories: () -> Unit, onIntro: () -> Unit, onAbout: () -> Unit, onTips: () -> Unit, onCompression: () -> Unit) {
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
            NoteFontRow(appearance.noteFont, settings::setNoteFont)

            SectionLabel(R.string.settings_media)
            val video by settings.video.collectAsStateWithLifecycle()
            SwitchRow(R.string.settings_videos, stringResource(R.string.settings_videos_body), checked = video.download, enabled = true) {
                settings.setVideo(video.copy(download = it))
            }
            SwitchRow(R.string.settings_wifi, stringResource(R.string.settings_wifi_body), checked = video.wifiOnly, enabled = video.download) {
                settings.setVideo(video.copy(wifiOnly = it))
            }
            container.videoTool?.let { VideoToolRows(it) }

            SectionLabel(R.string.nav_marea)
            ReminderRows(settings)

            SectionLabel(R.string.settings_storage)
            StorageBlock(storage, saves)
            NavRow(R.drawable.ic_movie, stringResource(R.string.compress_title), stringResource(R.string.settings_compress_body), onClick = onCompression)
            BackupRows(container)
            RegenerateRows(container)
            NavRow(
                R.drawable.ic_folder_open, stringResource(R.string.categories_title),
                pluralStringResource(R.plurals.settings_categories_count, categories.size, categories.size) + " · " +
                    pluralStringResource(R.plurals.settings_tags_count, tags.size, tags.size),
                onClick = onCategories,
            )
            NavRow(R.drawable.ic_lightbulb, stringResource(R.string.tips_title), stringResource(R.string.settings_tips_body), onClick = onTips)
            NavRow(R.drawable.ic_waving_hand, stringResource(R.string.settings_intro), stringResource(R.string.settings_intro_body), onClick = onIntro)
            NavRow(R.drawable.ic_code, stringResource(R.string.about_title), stringResource(R.string.settings_about_body, appVersion(context)), onClick = onAbout)
            container.updater?.let { UpdaterRows(it) }

            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FvIcon(R.drawable.ic_shield_lock, null, tint = cs.primary, size = 22.dp)
                val privacy = stringResource(R.string.settings_privacy) +
                    (if (container.videoTool != null) " " + stringResource(R.string.settings_privacy_ytdlp) else "")
                Text(privacy, style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            }
        }
    }
}

fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

/**
 * Exportar e importar copia (.zip) con el selector de archivos del sistema (SAF): sin permisos de almacenamiento.
 * Importar primero comprueba la copia y pide confirmación; al aceptar reemplaza todo y reinicia la app.
 */
@Composable
private fun BackupRows(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf<PreparedBackup?>(null) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val failedText = stringResource(R.string.backup_failed, "%s")
    val exportedText = stringResource(R.string.backup_exported)
    fun failed(e: Exception) = toast(failedText.replace("%s", e.message ?: e.javaClass.simpleName))

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                context.contentResolver.openOutputStream(uri)?.use { container.backup.export(it) } ?: error("No output")
                toast(exportedText)
            } catch (e: Exception) { failed(e) } finally { busy = false }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                prepared = context.contentResolver.openInputStream(uri)?.use { container.backup.prepare(it) } ?: error("No input")
            } catch (e: Exception) { failed(e) } finally { busy = false }
        }
    }
    val working = stringResource(R.string.backup_working)
    NavRow(R.drawable.ic_upload, stringResource(R.string.settings_export), if (busy) working else stringResource(R.string.settings_export_body), enabled = !busy) {
        exporter.launch("FeedVault-${LocalDate.now()}.zip")
    }
    NavRow(R.drawable.ic_download, stringResource(R.string.settings_import), if (busy) working else stringResource(R.string.settings_import_body), enabled = !busy) {
        importer.launch(arrayOf("application/zip", "application/octet-stream"))
    }

    prepared?.let { backup ->
        AlertDialog(
            onDismissRequest = { prepared = null; backup.dir.deleteRecursively() },
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = { Text(pluralStringResource(R.plurals.backup_import_body, backup.posts, backup.posts, formatDate(backup.createdAt))) },
            confirmButton = {
                TextButton(onClick = {
                    prepared = null
                    busy = true
                    scope.launch {
                        try {
                            container.workManager.cancelAllWork() // trabajos con ids del archivo viejo
                            container.backup.apply(backup)
                        } catch (e: Exception) {
                            failed(e)
                            kotlinx.coroutines.delay(3_000) // que se lea el aviso: Room ya está cerrado, hay que reiniciar igual
                        }
                        // Se reinicia el proceso y la app abre con la copia (o con el archivo de antes si falló).
                        context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
                        Runtime.getRuntime().exit(0)
                    }
                }) { Text(stringResource(R.string.action_replace), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { prepared = null; backup.dir.deleteRecursively() }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
internal fun SectionLabel(label: Int, top: androidx.compose.ui.unit.Dp = 20.dp) = Text(
    stringResource(label).uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = top, bottom = 8.dp),
)

/** yt-dlp (solo fdroid): versión en uso, «Actualizar ahora» e interruptor de la actualización diaria (D-021). */
@Composable
private fun VideoToolRows(tool: VideoTool) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(tool.autoUpdate) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    val version by produceState<String?>(null, refresh) { value = tool.version() }
    SwitchRow(R.string.settings_ytdlp_auto, stringResource(R.string.settings_ytdlp_auto_body), checked = auto, enabled = true) {
        tool.autoUpdate = it
        auto = it
    }
    val updated = stringResource(R.string.ytdlp_updated, "%s")
    val upToDate = stringResource(R.string.ytdlp_up_to_date, "%s")
    val failed = stringResource(R.string.ytdlp_failed, "%s")
    NavRow(
        R.drawable.ic_download, stringResource(R.string.settings_ytdlp_update),
        if (busy) stringResource(R.string.settings_ytdlp_checking) else stringResource(R.string.settings_ytdlp_version, version ?: "—"),
        enabled = !busy,
    ) {
        busy = true
        scope.launch {
            val text = when (val outcome = tool.updateNow()) {
                is UpdateOutcome.Updated -> updated.replace("%s", outcome.version)
                is UpdateOutcome.UpToDate -> upToDate.replace("%s", outcome.version)
                is UpdateOutcome.Failed -> failed.replace("%s", outcome.reason)
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            busy = false
            refresh++
        }
    }
}

/** Actualizador propio (D-047): interruptor y «Buscar ahora», que abre el diálogo si hay versión nueva. */
@Composable
private fun UpdaterRows(updater: com.d4vram.feedvault.update.AppUpdater) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(updater.enabled) }
    var busy by remember { mutableStateOf(false) }
    val available by updater.available.collectAsStateWithLifecycle()
    SwitchRow(R.string.settings_update_auto, stringResource(R.string.settings_update_auto_body), checked = enabled, enabled = true) {
        updater.enabled = it
        enabled = it
    }
    val current = com.d4vram.feedvault.BuildConfig.VERSION_NAME
    val upToDate = stringResource(R.string.update_up_to_date, current)
    val failed = stringResource(R.string.update_check_failed)
    NavRow(
        R.drawable.ic_download, stringResource(R.string.settings_update_check),
        when {
            busy -> stringResource(R.string.settings_ytdlp_checking)
            available != null -> stringResource(R.string.settings_update_available, available!!.version)
            else -> stringResource(R.string.settings_update_current, current)
        },
        enabled = !busy,
    ) {
        available?.let { return@NavRow updater.showDialog(it) }
        busy = true
        scope.launch {
            when (val result = updater.check(force = true)) {
                is com.d4vram.feedvault.update.CheckResult.Available -> updater.showDialog(result.release)
                com.d4vram.feedvault.update.CheckResult.UpToDate -> Toast.makeText(context, upToDate, Toast.LENGTH_LONG).show()
                com.d4vram.feedvault.update.CheckResult.Failed -> Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
            }
            busy = false
        }
    }
}

private val noteFontLabels = mapOf(
    NoteFont.SANS to R.string.settings_note_font_sans, NoteFont.SERIF to R.string.settings_note_font_serif,
    NoteFont.ITALIC to R.string.settings_note_font_italic, NoteFont.MONO to R.string.settings_note_font_mono,
)

/** «Fuente de las notas»: fila con la actual; el diálogo escribe cada opción en su propia fuente para verla antes de elegir. */
@Composable
private fun NoteFontRow(current: NoteFont, onPick: (NoteFont) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    NavRow(null, stringResource(R.string.settings_note_font), stringResource(R.string.settings_note_font_body), trailing = stringResource(noteFontLabels.getValue(current))) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.settings_note_font)) },
        text = {
            Column(Modifier.selectableGroup()) {
                NoteFont.entries.forEach { font ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(font == current, role = Role.RadioButton) { onPick(font); open = false },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = font == current, onClick = null)
                        Text(stringResource(noteFontLabels.getValue(font)), style = FeedVaultText.note(font))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun SwitchRow(title: Int, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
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

/**
 * Aviso diario de Marea (RF-17). Al encenderlo en Android 13+ se pide el permiso de notificaciones. Si se niega (o
 * Android ya no pregunta tras dos negativas, o las notificaciones de la app están apagadas), se queda apagado,
 * lo explica y abre los ajustes de notificaciones de la app: sin eso el interruptor parecía roto.
 * La hora se elige con el selector del sistema (respeta 12/24 h).
 */
@Composable
private fun ReminderRows(settings: com.d4vram.feedvault.AppSettings) {
    val context = LocalContext.current
    val reminder by settings.reminder.collectAsStateWithLifecycle()
    fun save(value: com.d4vram.feedvault.Reminder) {
        settings.setReminder(value)
        com.d4vram.feedvault.ui.marea.MareaReminder.apply(context, value.enabled, value.minuteOfDay)
    }
    fun cannotNotify() {
        android.widget.Toast.makeText(context, R.string.settings_reminder_blocked, android.widget.Toast.LENGTH_LONG).show()
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { if (com.d4vram.feedvault.ui.marea.MareaReminder.canNotify(context)) save(reminder.copy(enabled = true)) else cannotNotify() }
    val time = java.time.LocalTime.of(reminder.minuteOfDay / 60, reminder.minuteOfDay % 60)
        .format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
    SwitchRow(
        R.string.settings_reminder,
        if (reminder.enabled) stringResource(R.string.settings_reminder_on, time) else stringResource(R.string.settings_reminder_off),
        checked = reminder.enabled, enabled = true,
    ) { on ->
        if (on && !com.d4vram.feedvault.ui.marea.MareaReminder.canNotify(context)) {
            if (Build.VERSION.SDK_INT >= 33) askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else cannotNotify()
        } else {
            save(reminder.copy(enabled = on))
        }
    }
    if (reminder.enabled) {
        NavRow(null, stringResource(R.string.settings_reminder_time), stringResource(R.string.settings_reminder_time_body), trailing = time) {
            android.app.TimePickerDialog(
                context,
                { _, h, m -> save(reminder.copy(minuteOfDay = h * 60 + m)) },
                reminder.minuteOfDay / 60, reminder.minuteOfDay % 60,
                android.text.format.DateFormat.is24HourFormat(context),
            ).show()
        }
    }
}

/**
 * «Regenerar medios» de toda la biblioteca: por defecto solo lo que tiene algo que arreglar. Pide confirmación con
 * el número de posts y avisa del consumo de datos; mientras corre, la fila muestra «en curso» y deja cancelar.
 */
@Composable
private fun RegenerateRows(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by container.workManager.getWorkInfosForUniqueWorkFlow(com.d4vram.feedvault.save.BulkRegenerate.WORK_NAME)
        .collectAsStateWithLifecycle(emptyList())
    val busy = running.any { !it.state.isFinished }
    var items by remember { mutableStateOf<List<com.d4vram.feedvault.data.PostWithMedia>?>(null) }
    var all by remember { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(true) }
    val asked = remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    NavRow(
        R.drawable.ic_download, stringResource(R.string.regenerate_all),
        stringResource(if (busy) R.string.regenerate_all_running else R.string.regenerate_all_body),
        trailing = if (busy) stringResource(R.string.action_cancel) else null,
    ) {
        if (busy) {
            com.d4vram.feedvault.save.BulkRegenerate.cancel(container.workManager, context)
        } else {
            scope.launch { items = container.postDao.observeAllWithMedia().first() }
        }
    }

    items?.let { list ->
        val exists: (String) -> Boolean = { container.vaultRepository.mediaFile(it).exists() }
        val ids = remember(list, all) { com.d4vram.feedvault.save.BulkRegenerate.candidates(list, all, exists) }
        val captureOnly = remember(list, all) { com.d4vram.feedvault.save.BulkRegenerate.captureOnly(list, all, exists) }
        val skipped = remember(list, all) { com.d4vram.feedvault.save.BulkRegenerate.skippedCount(list, all, exists) }
        AlertDialog(
            onDismissRequest = { items = null },
            title = { Text(stringResource(R.string.regenerate_all)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ids.isEmpty()) stringResource(R.string.regenerate_none)
                        else pluralStringResource(R.plurals.regenerate_confirm, ids.size, ids.size),
                    )
                    if (captureOnly > 0) Text(pluralStringResource(R.plurals.regenerate_needs_capture, captureOnly, captureOnly))
                    if (skipped > 0) Text(pluralStringResource(if (all) R.plurals.regenerate_skipped_repeated else R.plurals.regenerate_skipped, skipped, skipped))
                    CheckRow(stringResource(R.string.regenerate_include_all), all) { all = it }
                    CheckRow(stringResource(R.string.regenerate_wifi_only), wifiOnly) { wifiOnly = it }
                }
            },
            confirmButton = {
                TextButton(enabled = ids.isNotEmpty(), onClick = {
                    items = null
                    if (Build.VERSION.SDK_INT >= 33 && !asked.value) {
                        asked.value = true
                        permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) // para ver el progreso; sin él funciona igual
                    }
                    com.d4vram.feedvault.save.BulkRegenerate.enqueue(container.workManager, ids, wifiOnly)
                }) { Text(stringResource(R.string.regenerate_start)) }
            },
            dismissButton = { TextButton(onClick = { items = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable { onChange(!checked) },
    verticalAlignment = Alignment.CenterVertically,
) {
    androidx.compose.material3.Checkbox(checked, onChange)
    Text(label, style = MaterialTheme.typography.bodyMedium)
}
