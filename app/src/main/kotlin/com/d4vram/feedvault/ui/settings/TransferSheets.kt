package com.d4vram.feedvault.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.save.BackupNotice
import com.d4vram.feedvault.save.BulkRegenerate
import com.d4vram.feedvault.save.CategoryConflict
import com.d4vram.feedvault.save.DuplicateMode
import com.d4vram.feedvault.save.ImportPreview
import com.d4vram.feedvault.save.PreparedBackup
import com.d4vram.feedvault.save.TransferFile
import com.d4vram.feedvault.save.TransferFormat
import com.d4vram.feedvault.save.WrongPasswordException
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.theme.FeedVaultText
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Los cuatro formatos de archivo. ZIP y FVAULT reemplazan todo al importar; JSON y CSV mezclan. */
enum class FileKind(val ext: String, val mime: String, @DrawableRes val icon: Int, @StringRes val title: Int, @StringRes val body: Int) {
    ZIP("zip", "application/zip", R.drawable.ic_archive, R.string.fmt_zip_title, R.string.fmt_zip_body),
    FVAULT("fvault", "application/octet-stream", R.drawable.ic_shield_lock, R.string.fmt_fvault_title, R.string.fmt_fvault_body),
    JSON("json", "application/json", R.drawable.ic_code, R.string.fmt_json_title, R.string.fmt_json_body),
    CSV("csv", "text/csv", R.drawable.ic_view_agenda, R.string.fmt_csv_title, R.string.fmt_csv_body);

    val replacesAll get() = this == ZIP || this == FVAULT
}

/** Tipos que el selector deja elegir al importar JSON/CSV: los móviles etiquetan un .csv de muchas formas. */
private val TRANSFER_MIMES = arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream")

/** Lo que espera confirmación tras leer un .json/.csv. [wholeCopy]: desde «Importar copia» (entran también los sin categoría). */
private data class PendingImport(val preview: ImportPreview, val wholeCopy: Boolean)

/**
 * Ajustes → Almacenamiento: Exportar / Importar copia (panel con los 4 formatos) y Exportar / Importar categorías.
 * Todo con el selector de archivos del sistema (SAF): sin permisos de almacenamiento.
 */
@Composable
internal fun TransferRows(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var exportSheet by remember { mutableStateOf(false) }
    var importSheet by remember { mutableStateOf(false) }
    var categoriesSheet by remember { mutableStateOf(false) }
    var askNewPassword by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    // rememberSaveable: el selector de archivos es otra Activity; si Android recrea la nuestra (modo oscuro, idioma,
    // poca RAM) mientras está abierto, sin esto se olvidaría qué se estaba importando.
    var encryptedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var passwordWrong by rememberSaveable { mutableStateOf(false) }
    var prepared by remember { mutableStateOf<PreparedBackup?>(null) }
    var pending by remember { mutableStateOf<PendingImport?>(null) }
    var recoverIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var importKind by rememberSaveable { mutableStateOf(FileKind.ZIP) }
    var importingCategories by rememberSaveable { mutableStateOf(false) }

    val failedText = stringResource(R.string.transfer_failed, "%s")
    val doneText = stringResource(R.string.transfer_exported)
    val nothingText = stringResource(R.string.import_nothing)
    val interruptedText = stringResource(R.string.transfer_interrupted)
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /** Corre [block] con la fila en «Trabajando…»; un fallo sale como aviso, nunca tira la app. */
    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { toast(failedText.replace("%s", e.message ?: e.javaClass.simpleName)) } finally { busy = false }
        }
    }

    fun output(uri: Uri?, write: suspend (java.io.OutputStream) -> Unit) {
        uri ?: return
        work {
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { write(it) } ?: error("No output") }
            toast(doneText)
        }
    }
    val zipOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.ZIP.mime)) { uri -> output(uri) { out -> BackupNotice.track(context, R.string.backup_notice_export) { container.backup.export(out, it) } } }
    val fvaultOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.FVAULT.mime)) { uri ->
        val password = exportPassword
        exportPassword = null
        if (uri == null) { password?.fill(' '); return@rememberLauncherForActivityResult }
        if (password == null) {
            // La contraseña no se guarda nunca (ni para sobrevivir a una recreación): se borra el archivo vacío y se avisa.
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
            toast(interruptedText)
            return@rememberLauncherForActivityResult
        }
        output(uri) { out -> try { BackupNotice.track(context, R.string.backup_notice_export) { container.backup.exportEncrypted(out, password, it) } } finally { password.fill(' ') } }
    }
    val jsonOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.JSON.mime)) { uri ->
        output(uri) { it.write(TransferFormat.toJson(container.transfer.export(null), appVersion(context)).toByteArray()) }
    }
    val csvOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.CSV.mime)) { uri ->
        output(uri) { it.write(TransferFormat.toCsv(container.transfer.export(null)).toByteArray()) }
    }

    fun readTransfer(uri: Uri, wholeCopy: Boolean) = work {
        val file = withContext(Dispatchers.IO) {
            TransferFormat.read(context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("No input"))
        }
        if (file.posts.isEmpty()) { toast(nothingText); return@work }
        pending = PendingImport(container.transfer.preview(file), wholeCopy)
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        when {
            importingCategories -> readTransfer(uri, wholeCopy = false)
            importKind == FileKind.ZIP -> work {
                prepared = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { container.backup.prepare(it) } ?: error("No input") }
            }
            importKind == FileKind.FVAULT -> { passwordWrong = false; encryptedUri = uri }
            else -> readTransfer(uri, wholeCopy = true)
        }
    }

    val working = stringResource(R.string.backup_working)
    NavRow(R.drawable.ic_upload, stringResource(R.string.settings_export), if (busy) working else stringResource(R.string.settings_export_body), enabled = !busy) { exportSheet = true }
    NavRow(R.drawable.ic_download, stringResource(R.string.settings_import), if (busy) working else stringResource(R.string.settings_import_body), enabled = !busy) { importSheet = true }
    NavRow(R.drawable.ic_share, stringResource(R.string.settings_export_categories), stringResource(R.string.settings_export_categories_body), enabled = !busy) { categoriesSheet = true }
    NavRow(R.drawable.ic_call_merge, stringResource(R.string.settings_import_categories), if (busy) working else stringResource(R.string.settings_import_categories_body), enabled = !busy) {
        importingCategories = true
        opener.launch(TRANSFER_MIMES)
    }

    val today = LocalDate.now()
    if (exportSheet) FormatSheet(R.string.settings_export, onDismiss = { exportSheet = false }) { kind ->
        exportSheet = false
        when (kind) {
            FileKind.ZIP -> zipOut.launch("FeedVault-$today.zip")
            FileKind.FVAULT -> askNewPassword = true
            FileKind.JSON -> jsonOut.launch("FeedVault-$today.json")
            FileKind.CSV -> csvOut.launch("FeedVault-$today.csv")
        }
    }
    if (importSheet) FormatSheet(R.string.transfer_import_title, warnReplace = true, onDismiss = { importSheet = false }) { kind ->
        importSheet = false
        importKind = kind
        importingCategories = false
        opener.launch(if (kind == FileKind.ZIP) arrayOf("application/zip", "application/octet-stream") else if (kind == FileKind.FVAULT) arrayOf("*/*") else TRANSFER_MIMES)
    }
    if (categoriesSheet) ExportCategoriesSheet(container, preselected = null, onDismiss = { categoriesSheet = false })

    if (askNewPassword) PasswordDialog(confirm = true, wrong = false, onDismiss = { askNewPassword = false }) { password ->
        askNewPassword = false
        exportPassword = password
        fvaultOut.launch("FeedVault-$today.fvault")
    }
    encryptedUri?.let { uri ->
        PasswordDialog(confirm = false, wrong = passwordWrong, onDismiss = { encryptedUri = null }) { password ->
            encryptedUri = null
            busy = true
            scope.launch {
                try {
                    prepared = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { container.backup.prepareEncrypted(it, password) } ?: error("No input")
                    }
                } catch (_: WrongPasswordException) {
                    passwordWrong = true
                    encryptedUri = uri // se vuelve a pedir, con el aviso
                } catch (e: Exception) {
                    toast(failedText.replace("%s", e.message ?: e.javaClass.simpleName))
                } finally {
                    password.fill(' ')
                    busy = false
                }
            }
        }
    }

    val backupFailed = stringResource(R.string.backup_failed, "%s")
    prepared?.let { backup ->
        ReplaceDialog(backup, onDismiss = { prepared = null; backup.dir.deleteRecursively() }) {
            prepared = null
            busy = true
            // Desde el scope de esta pantalla (no el del diálogo, que muere al cerrarse) y NonCancellable: a mitad del
            // cambio de base de datos, cancelar dejaría Room cerrado sin reiniciar (revisión final, paso 80).
            scope.launch {
                withContext(NonCancellable) {
                    try {
                        container.workManager.cancelAllWork() // trabajos con ids del archivo viejo
                        container.backup.apply(backup)
                    } catch (e: Exception) {
                        toast(backupFailed.replace("%s", e.message ?: e.javaClass.simpleName))
                        kotlinx.coroutines.delay(3_000) // que se lea el aviso: Room ya está cerrado, hay que reiniciar igual
                    }
                    // Se reinicia el proceso y la app abre con la copia (o con el archivo de antes si falló).
                    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
                    Runtime.getRuntime().exit(0)
                }
            }
        }
    }

    val doneNone = stringResource(R.string.import_done_none)
    val res = context.resources
    pending?.let { p ->
        ImportPreviewDialog(p.preview, includeUncategorized = p.wholeCopy, onDismiss = { pending = null }) { selected, conflict, duplicates ->
            pending = null
            work {
                val ids = container.transfer.import(p.preview, selected, conflict, includeUncategorized = p.wholeCopy, duplicates = duplicates)
                toast(if (ids.isEmpty()) doneNone else res.getQuantityString(R.plurals.import_done, ids.size, ids.size))
                recoverIds = ids
            }
        }
    }
    if (recoverIds.isNotEmpty()) RecoverMediaDialog(
        recoverIds.size,
        onDismiss = { recoverIds = emptyList() },
        onRecover = {
            BulkRegenerate.enqueue(container.workManager, recoverIds, container.settings.video.value.wifiOnly)
            recoverIds = emptyList()
        },
    )
}

/** Panel para elegir formato. Con [warnReplace], los que reemplazan todo lo dicen en rojo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormatSheet(@StringRes title: Int, warnReplace: Boolean = false, onDismiss: () -> Unit, onPick: (FileKind) -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
            FileKind.entries.forEach { kind ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable { onPick(kind) }.padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FvIcon(kind.icon, null, tint = cs.primary, size = 24.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(kind.title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(kind.body), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                        if (warnReplace && kind.replacesAll) {
                            Text(stringResource(R.string.transfer_replaces_all), style = FeedVaultText.meta, color = cs.error)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Exportar categorías: casillas, formato JSON/CSV, y Guardar (selector de archivos) o Compartir (hoja de Android).
 * También se abre desde Categorías con una ya marcada ([preselected]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportCategoriesSheet(container: AppContainer, preselected: Long?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories by container.postDao.observeCategories().collectAsState(emptyList())
    val counts by container.postDao.observeCategoryCounts().collectAsState(emptyList())
    val selected = remember { mutableStateListOf<Long>().apply { preselected?.let(::add) } }
    var kind by remember { mutableStateOf(FileKind.JSON) }
    val failedText = stringResource(R.string.transfer_failed, "%s")
    val doneText = stringResource(R.string.transfer_exported)
    val chooserTitle = stringResource(R.string.transfer_share_chooser)

    suspend fun content(): String {
        val file: TransferFile = container.transfer.export(selected.toSet())
        return if (kind == FileKind.JSON) TransferFormat.toJson(file, appVersion(context)) else TransferFormat.toCsv(file)
    }
    fun fileName(): String {
        val one = categories.filter { it.id in selected }.singleOrNull()?.name
        val base = one?.replace(Regex("""[^\p{L}\p{N} _-]"""), "_")?.trim() ?: "categories-${LocalDate.now()}"
        return "FeedVault-$base.${kind.ext}"
    }
    fun run(block: suspend () -> Unit) = scope.launch {
        try { block() } catch (e: Exception) { Toast.makeText(context, failedText.replace("%s", e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show() }
    }
    fun saveTo(uri: Uri?) {
        uri ?: return
        run {
            val text = content()
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("No output") }
            Toast.makeText(context, doneText, Toast.LENGTH_SHORT).show()
        }
    }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.JSON.mime), ::saveTo)
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileKind.CSV.mime), ::saveTo)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.settings_export_categories), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
            if (categories.isEmpty()) {
                Text(stringResource(R.string.export_categories_empty), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                return@Column
            }
            val all = selected.size == categories.size
            CheckRow(stringResource(R.string.export_categories_all), null, checked = all) { on ->
                selected.clear(); if (on) selected.addAll(categories.map { it.id })
            }
            // Lista con su propio scroll: con muchas categorías, el formato y los botones siguen a la vista.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                categories.forEach { cat ->
                    val n = counts.firstOrNull { it.categoryId == cat.id }?.n ?: 0
                    CheckRow(cat.name, pluralStringResource(R.plurals.categories_count, n, n), checked = cat.id in selected) { on ->
                        if (on) selected.add(cat.id) else selected.remove(cat.id)
                    }
                }
            }
            // Etiquetas cortas («CSV (hoja de cálculo)» se partía en dos líneas); qué es cada uno, en la línea de debajo.
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp)) {
                listOf(FileKind.JSON, FileKind.CSV).forEachIndexed { i, k ->
                    SegmentedButton(selected = kind == k, onClick = { kind = k }, shape = SegmentedButtonDefaults.itemShape(i, 2)) {
                        Text(k.ext.uppercase(), maxLines = 1)
                    }
                }
            }
            Text(
                stringResource(kind.body), style = FeedVaultText.meta, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            )
            // Guardar y Compartir: mismo ancho (weight 1 cada uno) y misma altura, uno al lado del otro.
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val enabled = selected.isNotEmpty()
                val half = Modifier.weight(1f).heightIn(min = 48.dp)
                FilledTonalButton(onClick = { (if (kind == FileKind.JSON) saveJson else saveCsv).launch(fileName()) }, enabled = enabled, modifier = half) {
                    FvIcon(R.drawable.ic_download, null, size = 18.dp)
                    Text(stringResource(R.string.action_save), Modifier.padding(start = 8.dp), maxLines = 1)
                }
                Button(onClick = { run { share(context, fileName(), kind, content(), chooserTitle) } }, enabled = enabled, modifier = half) {
                    FvIcon(R.drawable.ic_share, null, size = 18.dp)
                    Text(stringResource(R.string.transfer_share), Modifier.padding(start = 8.dp), maxLines = 1)
                }
            }
        }
    }
}

/** Escribe en cache/share/ (vaciada antes: nada de una lista anterior se queda ahí) y abre la hoja de compartir. */
private suspend fun share(context: Context, name: String, kind: FileKind, content: String, title: String) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        File(dir, name).apply { writeText(content) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(kind.mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, title))
}

@Composable
private fun CheckRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            body?.let { Text(it, style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/**
 * Contraseña con ojo para verla. [confirm] (al exportar): dos campos que deben coincidir, aviso de que no se puede
 * recuperar y aviso suave si es corta. Al importar, un campo y [wrong] si la anterior no valió.
 * ponytail: el texto vive como String en el estado de Compose (no se puede borrar de memoria); se entrega como CharArray.
 */
@Composable
private fun PasswordDialog(confirm: Boolean, wrong: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val mismatch = confirm && second.isNotEmpty() && first != second
    val ok = first.isNotEmpty() && (!confirm || first == second)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (confirm) R.string.password_title_set else R.string.password_title_enter)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PasswordField(first, { first = it }, R.string.password_field, error = if (wrong) stringResource(R.string.password_wrong) else null)
                if (confirm) {
                    PasswordField(second, { second = it }, R.string.password_repeat, error = if (mismatch) stringResource(R.string.password_mismatch) else null)
                    if (first.isNotEmpty() && first.length < 8) Text(stringResource(R.string.password_short), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.password_warning), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(first.toCharArray()) }, enabled = ok) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, @StringRes label: Int, error: String?) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = {
            FvIconButton(
                if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                stringResource(if (visible) R.string.password_hide else R.string.password_show),
                { visible = !visible },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Vista previa: por categoría, cuántos son nuevos y cuántos ya tienes; si alguna existe, Fusionar o Crear copia. */
@Composable
private fun ImportPreviewDialog(preview: ImportPreview, includeUncategorized: Boolean, onDismiss: () -> Unit, onImport: (Set<String>, CategoryConflict, DuplicateMode) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val selected = remember { mutableStateListOf<String>().apply { addAll(preview.perCategory.map { it.name }) } }
    var conflict by remember { mutableStateOf(CategoryConflict.MERGE) }
    val anyExists = preview.perCategory.any { it.exists && it.name in selected }
    var duplicates by remember { mutableStateOf(DuplicateMode.SKIP) }
    val existing = preview.perCategory.filter { it.name in selected }.sumOf { it.existing }
    // «Reemplazar» vacía la categoría tuya que recibe el archivo: solo tiene sentido al fusionar con una que ya existe.
    val canReplace = anyExists && conflict == CategoryConflict.MERGE
    // Si al desmarcar o elegir «Crear copia» deja de poder reemplazarse, vale como «Omitir» (sin escribir estado al pintar).
    val mode = if (duplicates == DuplicateMode.REPLACE && !canReplace) DuplicateMode.SKIP else duplicates
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_preview_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                preview.perCategory.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(c.name in selected, role = Role.Checkbox) { on -> if (on) selected.add(c.name) else selected.remove(c.name) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = c.name in selected, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(counts(c.newPosts, c.existing), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                        }
                        if (c.exists) {
                            Surface(color = cs.secondaryContainer, shape = RoundedCornerShape(8.dp), modifier = Modifier.padding(start = 8.dp)) {
                                Text(stringResource(R.string.import_exists_chip), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
                if (includeUncategorized && preview.uncategorized > 0) {
                    Text(pluralStringResource(R.plurals.import_uncategorized, preview.uncategorized, preview.uncategorized), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                }
                if (anyExists) {
                    Text(stringResource(R.string.import_conflict_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(CategoryConflict.MERGE to R.string.import_merge, CategoryConflict.COPY to R.string.import_copy).forEachIndexed { i, (value, label) ->
                            SegmentedButton(selected = conflict == value, onClick = { conflict = value }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(label)) }
                        }
                    }
                }
                if (existing > 0 || canReplace) {
                    Text(
                        if (existing > 0) pluralStringResource(R.plurals.import_duplicates_title, existing, existing) else stringResource(R.string.import_replace_only_title),
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    listOf(
                        Triple(DuplicateMode.SKIP, R.string.import_dup_skip, R.string.import_dup_skip_body),
                        Triple(DuplicateMode.OVERWRITE, R.string.import_dup_overwrite, R.string.import_dup_overwrite_body),
                        Triple(DuplicateMode.REPLACE, R.string.import_dup_replace, R.string.import_dup_replace_body),
                    ).filter { it.first != DuplicateMode.REPLACE || canReplace }
                        .filter { existing > 0 || it.first != DuplicateMode.OVERWRITE } // sin duplicados no hay nada que sobrescribir
                        .forEach { (option, title, body) ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(mode == option, role = Role.RadioButton) { duplicates = option },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = mode == option, onClick = null, modifier = Modifier.padding(end = 12.dp))
                                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                                    Text(stringResource(body), style = FeedVaultText.meta, color = if (option == DuplicateMode.REPLACE) cs.error else cs.onSurfaceVariant)
                                }
                            }
                        }
                }
                if (preview.discarded > 0) {
                    Spacer(Modifier.size(8.dp))
                    Text(pluralStringResource(R.plurals.import_discarded, preview.discarded, preview.discarded), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(selected.toSet(), conflict, mode) }, enabled = selected.isNotEmpty() || (includeUncategorized && preview.uncategorized > 0)) {
                Text(stringResource(R.string.action_import))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun counts(new: Int, existing: Int): String = listOfNotNull(
    pluralStringResource(R.plurals.import_new, new, new),
    if (existing > 0) pluralStringResource(R.plurals.import_existing, existing, existing) else null,
).joinToString(" · ")

/** Tras importar: «¿Quieres pulsar Recuperar medios…?». Ahora no → quedan «Importado», y Regenerar los recoge luego. */
@Composable
private fun RecoverMediaDialog(count: Int, onDismiss: () -> Unit, onRecover: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = { FvIcon(R.drawable.ic_downloading, null) },
    title = { Text(stringResource(R.string.recover_title)) },
    text = { Text(pluralStringResource(R.plurals.recover_body, count, count)) },
    confirmButton = { TextButton(onClick = onRecover) { Text(stringResource(R.string.recover_action)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_not_now)) } },
)

/** Confirmación de una copia .zip/.fvault: reemplaza todo y reinicia la app. El trabajo lo lanza quien llama ([onConfirm]). */
@Composable
private fun ReplaceDialog(backup: PreparedBackup, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.backup_import_title)) },
    text = { Text(pluralStringResource(R.plurals.backup_import_body, backup.posts, backup.posts, formatDate(backup.createdAt))) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_replace), color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
)
