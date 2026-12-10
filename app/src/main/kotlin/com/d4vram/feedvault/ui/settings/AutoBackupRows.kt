package com.d4vram.feedvault.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.AutoBackupSettings
import com.d4vram.feedvault.R
import com.d4vram.feedvault.save.AutoBackup
import java.text.DateFormat
import java.util.Date

/**
 * Copia automática: interruptor, carpeta (SAF), frecuencia, cuántas conservar y «Hacer copia ahora».
 * Encenderla sin carpeta abre el selector de carpetas; si el usuario lo cancela, se queda apagada.
 */
@Composable
internal fun AutoBackupRows(container: AppContainer) {
    val context = LocalContext.current
    val settings = container.settings
    val auto by settings.autoBackup.collectAsStateWithLifecycle()
    val now by AutoBackup.nowFlow(context).collectAsStateWithLifecycle(emptyList())
    val busy = now.any { !it.state.isFinished }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }

    fun save(value: AutoBackupSettings) {
        settings.setAutoBackup(value)
        AutoBackup.schedule(context, value)
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        // Sin permiso persistente, la carpeta deja de ser accesible al reiniciar el móvil.
        context.contentResolver.takePersistableUriPermission(uri, flags)
        auto.folder?.takeIf { it != uri.toString() }?.let { old ->
            runCatching { context.contentResolver.releasePersistableUriPermission(old.toUri(), flags) }
        }
        save(auto.copy(enabled = true, folder = uri.toString(), lastError = null))
    }

    val body = when {
        !auto.enabled -> stringResource(R.string.autobackup_off)
        auto.lastError != null -> stringResource(R.string.autobackup_failed, auto.lastError!!)
        auto.lastAt > 0 -> stringResource(
            R.string.autobackup_last, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(auto.lastAt)),
        )
        else -> stringResource(R.string.autobackup_never)
    }
    SwitchRow(R.string.autobackup_title, body, checked = auto.enabled, enabled = true) { on ->
        if (on && auto.folder == null) pickFolder.launch(null) else save(auto.copy(enabled = on))
    }
    if (!auto.enabled) return

    NavRow(R.drawable.ic_folder_open, stringResource(R.string.autobackup_folder), folderLabel(auto.folder)) { pickFolder.launch(null) }
    NavRow(null, stringResource(R.string.autobackup_interval), stringResource(R.string.autobackup_interval_body), trailing = intervalLabel(auto.intervalHours)) {
        dialog = "interval"
    }
    NavRow(null, stringResource(R.string.autobackup_keep), stringResource(R.string.autobackup_keep_body), trailing = auto.keep.toString()) {
        dialog = "keep"
    }
    NavRow(
        R.drawable.ic_download, stringResource(R.string.autobackup_now),
        stringResource(if (busy) R.string.backup_working else R.string.autobackup_now_body), enabled = !busy,
    ) { AutoBackup.runNow(context) }

    when (dialog) {
        "interval" -> IntervalDialog(auto.intervalHours, onDismiss = { dialog = null }) { save(auto.copy(intervalHours = it)); dialog = null }
        "keep" -> NumberDialog(R.string.autobackup_keep, R.string.autobackup_keep_label, auto.keep, 1..AutoBackupSettings.MAX_KEEP, onDismiss = { dialog = null }) {
            save(auto.copy(keep = it)); dialog = null
        }
    }
}

/** «primary:Documents/Copias» → «Documents/Copias». Sin carpeta, el aviso de elegir una. */
@Composable
private fun folderLabel(folder: String?): String =
    folder?.let { it.toUri().lastPathSegment?.substringAfter(':')?.ifBlank { "/" } } ?: stringResource(R.string.autobackup_folder_none)

@Composable
private fun intervalLabel(hours: Int): String = when (hours) {
    24 -> stringResource(R.string.autobackup_every_24h)
    168 -> stringResource(R.string.autobackup_every_week)
    else -> pluralStringResource(R.plurals.autobackup_every_days, hours / 24, hours / 24)
}

@Composable
private fun IntervalDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    if (custom) {
        NumberDialog(R.string.autobackup_custom_title, R.string.autobackup_custom_label, current / 24, 1..AutoBackupSettings.MAX_HOURS / 24, onDismiss) { onPick(it * 24) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autobackup_interval)) },
        text = {
            Column(Modifier.selectableGroup()) {
                AutoBackupSettings.PRESETS.forEach { hours -> RadioRow(intervalLabel(hours), hours == current) { onPick(hours) } }
                RadioRow(stringResource(R.string.autobackup_custom), current !in AutoBackupSettings.PRESETS) { custom = true }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    RadioButton(selected = selected, onClick = null)
    Text(label)
}

/** Campo numérico con su rango; «Aceptar» solo con un número válido. */
@Composable
private fun NumberDialog(title: Int, label: Int, initial: Int, range: IntRange, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()?.takeIf { it in range }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(3) }, singleLine = true,
                label = { Text(stringResource(label)) },
                supportingText = { Text(stringResource(R.string.autobackup_range, range.first, range.last)) },
                isError = value == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(enabled = value != null, onClick = { value?.let(onDone) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
