package com.d4vram.feedvault.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.ui.components.FvChip
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.marea.MareaMode
import com.d4vram.feedvault.ui.marea.MareaPicker
import com.d4vram.feedvault.ui.theme.FeedVaultText
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/**
 * Ajustes → Marea: cantidad (M5), reposo (F), qué vuelve (G), categorías (M4, E), lo aplazado (H)
 * y el recordatorio con sus días (I). Cada cambio de los cuatro primeros rehace la marea de hoy.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MareaSettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val settings = container.settings
    val config by settings.mareaConfig.collectAsStateWithLifecycle()
    val categories by container.postDao.observeCategories().collectAsStateWithLifecycle(emptyList())
    val startOfToday = remember { LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    val snoozed by container.postDao.observeSnoozed(startOfToday).collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.nav_marea), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            MareaSizeRow(settings)
            Choice(
                R.string.settings_marea_rest, R.string.settings_marea_rest_body, MareaPicker.REST_OPTIONS,
                { stringResource(REST_LABELS.getValue(it)) }, config.restDays,
            ) { settings.setMareaConfig(config.copy(restDays = it)) }
            Choice(
                R.string.settings_marea_mode, MODE_BODIES.getValue(config.mode), MareaMode.entries,
                { stringResource(MODE_LABELS.getValue(it)) }, config.mode,
            ) { settings.setMareaConfig(config.copy(mode = it)) }

            if (categories.isNotEmpty()) {
                SectionLabel(R.string.settings_marea_categories)
                Text(
                    stringResource(R.string.settings_marea_categories_body), Modifier.padding(horizontal = 20.dp),
                    style = FeedVaultText.meta, color = cs.onSurfaceVariant,
                )
                // Marcada = entra en Marea. Se guarda la lista de las que NO entran: una categoría nueva entra sola.
                categories.forEach { cat ->
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        CheckRow(cat.name, checked = cat.id !in config.excluded) { on ->
                            settings.setMareaConfig(config.copy(excluded = if (on) config.excluded - cat.id else config.excluded + cat.id))
                        }
                    }
                }
            }

            SectionLabel(R.string.settings_marea_snoozed)
            if (snoozed.isEmpty()) {
                Text(stringResource(R.string.settings_marea_snoozed_empty), Modifier.padding(horizontal = 20.dp), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
            }
            snoozed.forEach { post ->
                SnoozedRow(post) { scope.launch { container.postDao.setSnoozedUntil(post.id, null) } }
            }

            SectionLabel(R.string.settings_reminder)
            ReminderRows(settings)

            SectionLabel(R.string.settings_week)
            WeekNoticeRows(settings)

            // Widget discreto (D-079): apagado por defecto; colocar un widget ya es decisión del usuario.
            SectionLabel(R.string.settings_widget)
            val discreet by settings.widgetDiscreet.collectAsStateWithLifecycle()
            val context = LocalContext.current
            SwitchRow(R.string.settings_widget_discreet, stringResource(R.string.settings_widget_discreet_body), discreet, enabled = true) { on ->
                settings.setWidgetDiscreet(on)
                com.d4vram.feedvault.ui.marea.MareaWidget.refresh(context)
            }
        }
    }
}

/** Un post aplazado (H): de qué va, cuándo vuelve y «Cancelar» (vuelve a poder salir en la próxima marea). */
@Composable
private fun SnoozedRow(post: Post, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val what = post.title?.takeIf { it.isNotBlank() }
        ?: post.text?.takeIf { it.isNotBlank() }?.let(Markdown::plain)
        ?: post.canonicalUrl.substringAfter("://").substringBefore('/')
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(what, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.marea_snoozed_until, formatDate(post.snoozedUntil ?: 0)), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.marea_snoozed_cancel)) }
    }
}

/** Selector de una opción entre pocas (segmentado), con título y explicación. */
@Composable
private fun <T> Choice(title: Int, body: Int, options: List<T>, label: @Composable (T) -> String, current: T, onPick: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = current == option, onClick = { onPick(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Text(stringResource(body), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val REST_LABELS = mapOf(1 to R.string.marea_rest_1, 7 to R.string.marea_rest_7, 30 to R.string.marea_rest_30)
private val MODE_LABELS = mapOf(MareaMode.BALANCED to R.string.marea_mode_balanced, MareaMode.FORGOTTEN to R.string.marea_mode_forgotten, MareaMode.FAVORITES to R.string.marea_mode_favorites)
private val MODE_BODIES = mapOf(MareaMode.BALANCED to R.string.marea_mode_balanced_body, MareaMode.FORGOTTEN to R.string.marea_mode_forgotten_body, MareaMode.FAVORITES to R.string.marea_mode_favorites_body)

/** Cuántos posts trae Marea cada día (M5). Mismo selector que la calidad de vídeo en Compresión. */
@Composable
private fun MareaSizeRow(settings: com.d4vram.feedvault.AppSettings) {
    val config by settings.mareaConfig.collectAsStateWithLifecycle()
    val size = config.size
    val sizes = com.d4vram.feedvault.ui.marea.MareaPicker.SIZES
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.settings_marea_size), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            sizes.forEachIndexed { i, n ->
                SegmentedButton(
                    selected = size == n,
                    onClick = { settings.setMareaConfig(config.copy(size = n)) },
                    shape = SegmentedButtonDefaults.itemShape(i, sizes.size),
                ) { Text(n.toString()) }
            }
        }
        Text(stringResource(R.string.settings_marea_size_body), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val turnOn = rememberNotifyTurnOn(R.string.settings_reminder_blocked) { save(reminder.copy(enabled = true)) }
    val time = java.time.LocalTime.of(reminder.minuteOfDay / 60, reminder.minuteOfDay % 60)
        .format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
    SwitchRow(
        R.string.settings_reminder,
        if (reminder.enabled) stringResource(R.string.settings_reminder_on, time) else stringResource(R.string.settings_reminder_off),
        checked = reminder.enabled, enabled = true,
    ) { on -> if (on) turnOn() else save(reminder.copy(enabled = false)) }
    if (reminder.enabled) {
        NavRow(null, stringResource(R.string.settings_reminder_time), stringResource(R.string.settings_reminder_time_body), trailing = time) {
            android.app.TimePickerDialog(
                context,
                { _, h, m -> save(reminder.copy(minuteOfDay = h * 60 + m)) },
                reminder.minuteOfDay / 60, reminder.minuteOfDay % 60,
                android.text.format.DateFormat.is24HourFormat(context),
            ).show()
        }
        ReminderDaysRow(reminder.days) { save(reminder.copy(days = it)) }
    }
}

/**
 * Encender un aviso: con permiso, [onAllowed]; en Android 13+ sin permiso, lo pide. Si se niega (o las notificaciones
 * de la app están apagadas), el interruptor se queda apagado, se explica con [blocked] y se abren los ajustes de
 * notificaciones de la app: sin eso el interruptor parecía roto.
 */
@Composable
private fun rememberNotifyTurnOn(blocked: Int, onAllowed: () -> Unit): () -> Unit {
    val context = LocalContext.current
    fun cannotNotify() {
        android.widget.Toast.makeText(context, blocked, android.widget.Toast.LENGTH_LONG).show()
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { if (com.d4vram.feedvault.ui.marea.MareaReminder.canNotify(context)) onAllowed() else cannotNotify() }
    return {
        when {
            com.d4vram.feedvault.ui.marea.MareaReminder.canNotify(context) -> onAllowed()
            android.os.Build.VERSION.SDK_INT >= 33 -> askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else -> cannotNotify()
        }
    }
}

/**
 * Aviso del resumen semanal (D-078): apagado por defecto; la tarjeta de Marea sale igual. Un día y una hora
 * (domingo, 19:00). Avisa de la semana que acaba ese día o de la última cerrada.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekNoticeRows(settings: com.d4vram.feedvault.AppSettings) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val notice by settings.weekNotice.collectAsStateWithLifecycle()
    fun save(value: com.d4vram.feedvault.WeekNotice) {
        settings.setWeekNotice(value)
        com.d4vram.feedvault.ui.marea.WeekNoticeSchedule.apply(context, value)
    }
    val turnOn = rememberNotifyTurnOn(R.string.settings_week_blocked) { save(notice.copy(enabled = true)) }
    val time = java.time.LocalTime.of(notice.minuteOfDay / 60, notice.minuteOfDay % 60)
        .format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
    SwitchRow(
        R.string.settings_week_notice,
        if (notice.enabled) stringResource(R.string.settings_week_on, notice.day.getDisplayName(TextStyle.FULL, locale), time)
        else stringResource(R.string.settings_week_off),
        checked = notice.enabled, enabled = true,
    ) { on -> if (on) turnOn() else save(notice.copy(enabled = false)) }
    if (notice.enabled) {
        NavRow(null, stringResource(R.string.settings_reminder_time), stringResource(R.string.settings_reminder_time_body), trailing = time) {
            android.app.TimePickerDialog(
                context,
                { _, h, m -> save(notice.copy(minuteOfDay = h * 60 + m)) },
                notice.minuteOfDay / 60, notice.minuteOfDay % 60,
                android.text.format.DateFormat.is24HourFormat(context),
            ).show()
        }
        // Un solo día: fichas como las del recordatorio, pero solo una marcada.
        val first = WeekFields.of(locale).firstDayOfWeek
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.settings_week_day), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (0L until 7).map { first.plus(it) }.forEach { day ->
                    FvChip(day.getDisplayName(TextStyle.SHORT, locale), selected = day == notice.day, onClick = { save(notice.copy(day = day)) })
                }
            }
        }
    }
}

/** Qué días avisa (I): una ficha por día, empezando por el primer día de la semana del idioma. Siempre queda uno. */
@Composable
private fun ReminderDaysRow(days: Set<DayOfWeek>, onChange: (Set<DayOfWeek>) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val first = WeekFields.of(locale).firstDayOfWeek
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.settings_reminder_days), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (0L until 7).map { first.plus(it) }.forEach { day ->
                val on = day in days
                FvChip(
                    day.getDisplayName(TextStyle.SHORT, locale), selected = on,
                    // Quitar el último día dejaría el aviso encendido sin sonar nunca: no se permite.
                    onClick = { if (!on) onChange(days + day) else if (days.size > 1) onChange(days - day) },
                )
            }
        }
        Text(stringResource(R.string.settings_reminder_days_body), style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

