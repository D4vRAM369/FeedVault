package com.d4vram.feedvault

import android.content.SharedPreferences
import com.d4vram.feedvault.ui.marea.MareaConfig
import com.d4vram.feedvault.ui.marea.MareaMode
import com.d4vram.feedvault.ui.marea.MareaPicker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.LocalDate

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Fuente de «Tu nota». SANS por defecto: la cursiva serif era bonita pero poco legible (2026-12-09). */
enum class NoteFont { SANS, SERIF, ITALIC, MONO }

/**
 * Fuente de títulos y texto de lectura. SANS (Instrument Sans) por defecto; SERIF (Newsreader), HYPERLEGIBLE
 * (Atkinson Hyperlegible Next, también en la interfaz) y LITERATA solo si se eligen (2026-12-16).
 * Se guarda por nombre: no renombrar valores, sí añadir.
 */
enum class AppFont { SANS, SERIF, HYPERLEGIBLE, LITERATA }

data class Appearance(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val noteFont: NoteFont = NoteFont.SANS,
    val appFont: AppFont = AppFont.SANS,
)

/** Vídeos siempre se intentan guardar; [wifiOnly] permite esperar al wifi (D-028). */
data class VideoSettings(val wifiOnly: Boolean = false)

/** Rescatado (D-074): comprobar el original al abrir y repaso semanal. Los dos apagados: cada uno avisa a la red de que ese post se abre o se guarda. */
data class RescueSettings(val onOpen: Boolean = false, val weekly: Boolean = false)

/** Compresión: [maxHeight] tope de los vídeos que baja yt-dlp (720/480/360); [onSave] = recomprimir a HEVC al guardar. */
data class CompressionSettings(val maxHeight: Int = 720, val onSave: Boolean = false) {
    companion object { val HEIGHTS = listOf(720, 480, 360) }
}

/** Aviso diario de Marea: apagado por defecto (RF-17); [minuteOfDay] 0…1439, 9:00 por defecto; [days] en que avisa (I), todos por defecto. */
data class Reminder(val enabled: Boolean = false, val minuteOfDay: Int = 9 * 60, val days: Set<DayOfWeek> = DayOfWeek.entries.toSet()) {
    companion object {
        /** Los días caben en 7 bits (lunes = bit 0): un solo entero en las preferencias. */
        fun daysToBits(days: Set<DayOfWeek>): Int = days.sumOf { 1 shl it.ordinal }
        fun bitsToDays(bits: Int): Set<DayOfWeek> = DayOfWeek.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet()
    }
}

/**
 * Copia automática a una carpeta elegida con SAF ([folder] = URI del árbol). Se conservan las [keep] más nuevas
 * (3 por defecto); cada [intervalHours] (24 h…). [lastAt]/[lastError]: resultado de la última, para Ajustes.
 */
/** Aviso del resumen semanal (D-078): apagado por defecto; domingo a las 19:00 si se enciende. */
data class WeekNotice(val enabled: Boolean = false, val day: DayOfWeek = DayOfWeek.SUNDAY, val minuteOfDay: Int = 19 * 60)

data class AutoBackupSettings(
    val enabled: Boolean = false,
    val folder: String? = null,
    val keep: Int = 3,
    val intervalHours: Int = 24,
    val lastAt: Long = 0L,
    val lastError: String? = null,
) {
    companion object {
        /** 24 h, 2 d, 3 d, 5 d, 1 sem. Cualquier otro valor es «Personalizado». */
        val PRESETS = listOf(24, 48, 72, 120, 168)
        const val MAX_KEEP = 30
        /** Personalizado: hasta 90 días. */
        const val MAX_HOURS = 90 * 24
    }
}

/**
 * Ajustes del móvil. SharedPreferences, como las búsquedas recientes: tres valores no justifican
 * DataStore (otra dependencia). ponytail: migrar a DataStore si crecen o se leen en caliente desde varios procesos.
 */
class AppSettings(private val prefs: SharedPreferences) {
    private val _appearance = MutableStateFlow(
        Appearance(
            theme = prefs.getString(THEME, null)?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs.getBoolean(DYNAMIC, false),
            // Valor desconocido (versión futura, copia rara) → la predeterminada, nunca un cierre.
            noteFont = prefs.getString(NOTE_FONT, null)?.let { runCatching { NoteFont.valueOf(it) }.getOrNull() } ?: NoteFont.SANS,
            appFont = prefs.getString(APP_FONT, null)?.let { runCatching { AppFont.valueOf(it) }.getOrNull() } ?: AppFont.SANS,
        ),
    )
    val appearance: StateFlow<Appearance> = _appearance.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString(THEME, mode.name).apply()
        _appearance.value = _appearance.value.copy(theme = mode)
    }

    fun setDynamicColor(on: Boolean) {
        prefs.edit().putBoolean(DYNAMIC, on).apply()
        _appearance.value = _appearance.value.copy(dynamicColor = on)
    }

    fun setNoteFont(font: NoteFont) {
        prefs.edit().putString(NOTE_FONT, font.name).apply()
        _appearance.value = _appearance.value.copy(noteFont = font)
    }

    fun setAppFont(font: AppFont) {
        prefs.edit().putString(APP_FONT, font.name).apply()
        _appearance.value = _appearance.value.copy(appFont = font)
    }

    private val _reminder = MutableStateFlow(
        Reminder(
            prefs.getBoolean(REMINDER, false), prefs.getInt(REMINDER_AT, 9 * 60),
            // Ningún día marcado (valor raro) = todos: un aviso encendido que nunca suena parecería roto.
            Reminder.bitsToDays(prefs.getInt(REMINDER_DAYS, ALL_DAYS)).ifEmpty { DayOfWeek.entries.toSet() },
        ),
    )
    val reminder: StateFlow<Reminder> = _reminder.asStateFlow()

    fun setReminder(value: Reminder) {
        prefs.edit().putBoolean(REMINDER, value.enabled).putInt(REMINDER_AT, value.minuteOfDay)
            .putInt(REMINDER_DAYS, Reminder.daysToBits(value.days)).apply()
        _reminder.value = value
    }

    private val _video = MutableStateFlow(VideoSettings(prefs.getBoolean(VIDEO_WIFI_ONLY, false)))
    val video: StateFlow<VideoSettings> = _video.asStateFlow()

    fun setVideo(value: VideoSettings) {
        prefs.edit().putBoolean(VIDEO_WIFI_ONLY, value.wifiOnly).apply()
        _video.value = value
    }

    private val _rescue = MutableStateFlow(RescueSettings(prefs.getBoolean(RESCUE_ON_OPEN, false), prefs.getBoolean(RESCUE_WEEKLY, false)))
    val rescue: StateFlow<RescueSettings> = _rescue.asStateFlow()

    fun setRescue(value: RescueSettings) {
        prefs.edit().putBoolean(RESCUE_ON_OPEN, value.onOpen).putBoolean(RESCUE_WEEKLY, value.weekly).apply()
        _rescue.value = value
    }

    private val _compression = MutableStateFlow(
        CompressionSettings(
            // Valor raro (copia, versión futura) → 720, nunca un -S inválido para yt-dlp.
            maxHeight = prefs.getInt(VIDEO_MAX_HEIGHT, 720).takeIf { it in CompressionSettings.HEIGHTS } ?: 720,
            onSave = prefs.getBoolean(COMPRESS_ON_SAVE, false),
        ),
    )
    val compression: StateFlow<CompressionSettings> = _compression.asStateFlow()

    fun setCompression(value: CompressionSettings) {
        prefs.edit().putInt(VIDEO_MAX_HEIGHT, value.maxHeight).putBoolean(COMPRESS_ON_SAVE, value.onSave).apply()
        _compression.value = value
    }

    private val _autoBackup = MutableStateFlow(
        AutoBackupSettings(
            enabled = prefs.getBoolean(AUTO_BACKUP, false),
            folder = prefs.getString(AUTO_BACKUP_FOLDER, null),
            keep = prefs.getInt(AUTO_BACKUP_KEEP, 3).coerceIn(1, AutoBackupSettings.MAX_KEEP),
            intervalHours = prefs.getInt(AUTO_BACKUP_HOURS, 24).coerceIn(24, AutoBackupSettings.MAX_HOURS),
            lastAt = prefs.getLong(AUTO_BACKUP_LAST_AT, 0L),
            lastError = prefs.getString(AUTO_BACKUP_LAST_ERROR, null),
        ),
    )
    val autoBackup: StateFlow<AutoBackupSettings> = _autoBackup.asStateFlow()

    fun setAutoBackup(value: AutoBackupSettings) {
        prefs.edit().putBoolean(AUTO_BACKUP, value.enabled).putString(AUTO_BACKUP_FOLDER, value.folder)
            .putInt(AUTO_BACKUP_KEEP, value.keep).putInt(AUTO_BACKUP_HOURS, value.intervalHours)
            .putLong(AUTO_BACKUP_LAST_AT, value.lastAt).putString(AUTO_BACKUP_LAST_ERROR, value.lastError).apply()
        _autoBackup.value = value
    }

    var onboardingDone: Boolean
        get() = prefs.getBoolean(ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(ONBOARDING, value).apply()

    /** Ya vio la página del actualizador (en la introducción, o sola tras actualizar a la 1.5.0). */
    var updaterIntroSeen: Boolean
        get() = prefs.getBoolean(UPDATER_INTRO, false)
        set(value) = prefs.edit().putBoolean(UPDATER_INTRO, value).apply()

    /** Página «Guarda cualquier web» (2.0) vista: quien ya hizo la introducción la ve una vez al actualizar. */
    var highlightIntroSeen: Boolean
        get() = prefs.getBoolean(HIGHLIGHT_INTRO, false)
        set(value) = prefs.edit().putBoolean(HIGHLIGHT_INTRO, value).apply()

    var rescueIntroSeen: Boolean
        get() = prefs.getBoolean(RESCUE_INTRO, false)
        set(value) = prefs.edit().putBoolean(RESCUE_INTRO, value).apply()

    var webIntroSeen: Boolean
        get() = prefs.getBoolean(WEB_INTRO, false)
        set(value) = prefs.edit().putBoolean(WEB_INTRO, value).apply()

    /** Página «Traducir en el móvil» (D-050) vista: quien ya hizo la introducción la ve una vez al actualizar. */
    var translationIntroSeen: Boolean
        get() = prefs.getBoolean(TRANSLATION_INTRO, false)
        set(value) = prefs.edit().putBoolean(TRANSLATION_INTRO, value).apply()

    /** versionCode cuyas novedades ya vio: al actualizar a una mayor, sale el diálogo «Novedades». */
    var notesSeenVersion: Int
        get() = prefs.getInt(NOTES_SEEN, 0)
        set(value) = prefs.edit().putInt(NOTES_SEEN, value).apply()

    /** Ya abrió el grupo de Telegram desde la app: la invitación no vuelve a salir. En la 2.0.4 la misma clave era «ya la vio». */
    var telegramGroupOpened: Boolean
        get() = prefs.getBoolean(TELEGRAM_OPENED, false)
        set(value) = prefs.edit().putBoolean(TELEGRAM_OPENED, value).apply()

    /** Veces que se ha cerrado la invitación y día (epoch) de la última. */
    val telegramInviteShown: Int get() = prefs.getInt(TELEGRAM_SHOWN, 0)
    val telegramInviteDay: Long get() = prefs.getLong(TELEGRAM_DAY, 0)

    fun countTelegramInvite(today: Long) =
        prefs.edit().putInt(TELEGRAM_SHOWN, telegramInviteShown + 1).putLong(TELEGRAM_DAY, today).apply()

    /** Vista de la Biblioteca recordada entre sesiones: orden, rejilla/lista y filtros. Valores crudos
     * (nombres de enum e ids); [LibraryViewModel] mapea y valida. [Long.MIN_VALUE] = sin id guardado. */
    var librarySortName: String?
        get() = prefs.getString(LIBRARY_SORT, null)
        set(value) = prefs.edit().putString(LIBRARY_SORT, value).apply()

    var libraryGrid: Boolean
        get() = prefs.getBoolean(LIBRARY_GRID, true)
        set(value) = prefs.edit().putBoolean(LIBRARY_GRID, value).apply()

    var libraryFavoritesOnly: Boolean
        get() = prefs.getBoolean(LIBRARY_FAV, false)
        set(value) = prefs.edit().putBoolean(LIBRARY_FAV, value).apply()

    var libraryArchivedOnly: Boolean
        get() = prefs.getBoolean(LIBRARY_ARCHIVED, false)
        set(value) = prefs.edit().putBoolean(LIBRARY_ARCHIVED, value).apply()

    var libraryIncompleteOnly: Boolean
        get() = prefs.getBoolean(LIBRARY_INCOMPLETE, false)
        set(value) = prefs.edit().putBoolean(LIBRARY_INCOMPLETE, value).apply()

    var libraryNetworkName: String?
        get() = prefs.getString(LIBRARY_NETWORK, null)
        set(value) = prefs.edit().putString(LIBRARY_NETWORK, value).apply()

    var libraryTagId: Long
        get() = prefs.getLong(LIBRARY_TAG, Long.MIN_VALUE)
        set(value) = prefs.edit().putLong(LIBRARY_TAG, value).apply()

    /** -1 = sin categoría; [Long.MIN_VALUE] = sin filtro de categoría guardado. */
    var libraryCategoryId: Long
        get() = prefs.getLong(LIBRARY_CAT, Long.MIN_VALUE)
        set(value) = prefs.edit().putLong(LIBRARY_CAT, value).apply()

    /** La marea del día se fija al abrirla la primera vez: abrir un post no la reordena. */
    fun mareaFor(day: LocalDate): List<Long>? {
        if (prefs.getString(MAREA_DAY, null) != day.toString()) return null
        return prefs.getString(MAREA_IDS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }

    private val _mareaConfig = MutableStateFlow(
        MareaConfig().let { d ->
            // Valor raro (copia, versión futura) → el de fábrica, nunca una marea vacía por un ajuste roto.
            MareaConfig(
                size = prefs.getInt(MAREA_SIZE, d.size).takeIf { it in MareaPicker.SIZES } ?: d.size,
                restDays = prefs.getInt(MAREA_REST, d.restDays).takeIf { it in MareaPicker.REST_OPTIONS } ?: d.restDays,
                mode = MareaMode.entries.firstOrNull { it.name == prefs.getString(MAREA_MODE, null) } ?: d.mode,
                excluded = prefs.getStringSet(MAREA_EXCLUDED, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            )
        },
    )
    /** Ajustes de Marea: cantidad (M5), reposo (F), tipo (G) y categorías excluidas (M4). */
    val mareaConfig: StateFlow<MareaConfig> = _mareaConfig.asStateFlow()

    /** Cambiarlos rehace la marea de hoy, para verlo al momento (con la misma semilla: cambiar la cantidad la alarga o recorta por el final). */
    fun setMareaConfig(config: MareaConfig) {
        prefs.edit()
            .putInt(MAREA_SIZE, config.size).putInt(MAREA_REST, config.restDays).putString(MAREA_MODE, config.mode.name)
            .putStringSet(MAREA_EXCLUDED, config.excluded.map(Long::toString).toSet())
            .remove(MAREA_DAY).apply()
        _mareaConfig.value = config
    }

    /** Marea de subrayados de [day]: los ids, para que verla no la reordene (como [mareaFor]). */
    fun mareaHighlightsFor(day: LocalDate): List<Long>? {
        if (prefs.getString(MAREA_HL_DAY, null) != day.toString()) return null
        return prefs.getString(MAREA_HL_IDS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }

    fun setMareaHighlights(day: LocalDate, ids: List<Long>) =
        prefs.edit().putString(MAREA_HL_DAY, day.toString()).putString(MAREA_HL_IDS, ids.joinToString(",")).apply()

    private val _weekNotice = MutableStateFlow(
        WeekNotice(
            prefs.getBoolean(WEEK_NOTICE, false),
            DayOfWeek.entries.getOrNull(prefs.getInt(WEEK_NOTICE_DAY, DayOfWeek.SUNDAY.ordinal)) ?: DayOfWeek.SUNDAY,
            prefs.getInt(WEEK_NOTICE_AT, 19 * 60).coerceIn(0, 24 * 60 - 1),
        ),
    )
    val weekNotice: StateFlow<WeekNotice> = _weekNotice.asStateFlow()

    fun setWeekNotice(value: WeekNotice) {
        prefs.edit().putBoolean(WEEK_NOTICE, value.enabled).putInt(WEEK_NOTICE_DAY, value.day.ordinal).putInt(WEEK_NOTICE_AT, value.minuteOfDay).apply()
        _weekNotice.value = value
    }

    /** «Volviste a abrir» congelado de la semana que acabó en [end] (ver [com.d4vram.feedvault.ui.marea.WeekSummary.load]). */
    fun weekReopened(end: LocalDate): Int? =
        prefs.getString(WEEK_REOPENED, null)?.split(':')?.takeIf { it.size == 2 && it[0] == end.toString() }?.get(1)?.toIntOrNull()

    fun setWeekReopened(end: LocalDate, count: Int) = prefs.edit().putString(WEEK_REOPENED, "$end:$count").apply()

    /** «Ocultar» en la tarjeta de Marea: no vuelve a salir hasta la semana siguiente. */
    fun weekHidden(end: LocalDate): Boolean = prefs.getString(WEEK_HIDDEN, null) == end.toString()
    fun hideWeek(end: LocalDate) = prefs.edit().putString(WEEK_HIDDEN, end.toString()).apply()

    private val _widgetDiscreet = MutableStateFlow(prefs.getBoolean(WIDGET_DISCREET, false))
    /** Widget discreto: el mediano enseña solo el número, como el pequeño (nada de contenido en la pantalla de inicio). */
    val widgetDiscreet: StateFlow<Boolean> = _widgetDiscreet.asStateFlow()

    fun setWidgetDiscreet(on: Boolean) {
        prefs.edit().putBoolean(WIDGET_DISCREET, on).apply()
        _widgetDiscreet.value = on
    }

    fun setMarea(day: LocalDate, ids: List<Long>) =
        prefs.edit().putString(MAREA_DAY, day.toString()).putString(MAREA_IDS, ids.joinToString(",")).apply()

    private companion object {
        const val THEME = "theme"
        const val DYNAMIC = "dynamic_color"
        const val NOTE_FONT = "note_font"
        const val APP_FONT = "app_font"
        const val ONBOARDING = "onboarding_done"
        const val UPDATER_INTRO = "updater_intro_seen"
        const val TRANSLATION_INTRO = "translation_intro_seen"
        const val WEB_INTRO = "web_intro_seen"
        const val RESCUE_INTRO = "rescue_intro_seen"
        const val HIGHLIGHT_INTRO = "highlight_intro_seen"
        const val NOTES_SEEN = "notes_seen_version"
        const val TELEGRAM_OPENED = "telegram_invite_seen"
        const val TELEGRAM_SHOWN = "telegram_invite_shown"
        const val TELEGRAM_DAY = "telegram_invite_day"
        const val MAREA_DAY = "marea_day"
        const val MAREA_IDS = "marea_ids"
        const val MAREA_HL_DAY = "marea_highlights_day"
        const val MAREA_HL_IDS = "marea_highlights_ids"
        const val MAREA_SIZE = "marea_size"
        const val MAREA_REST = "marea_rest_days"
        const val MAREA_MODE = "marea_mode"
        const val MAREA_EXCLUDED = "marea_excluded_categories"
        const val REMINDER = "marea_reminder"
        const val REMINDER_AT = "marea_reminder_at"
        const val REMINDER_DAYS = "marea_reminder_days"
        const val ALL_DAYS = 0b1111111
        const val WEEK_NOTICE = "week_notice"
        const val WEEK_NOTICE_DAY = "week_notice_day"
        const val WEEK_NOTICE_AT = "week_notice_at"
        const val WEEK_REOPENED = "week_reopened"
        const val WEEK_HIDDEN = "week_hidden"
        const val WIDGET_DISCREET = "widget_discreet"
        const val VIDEO_WIFI_ONLY = "video_wifi_only"
        const val RESCUE_ON_OPEN = "rescue_on_open"
        const val RESCUE_WEEKLY = "rescue_weekly"
        const val VIDEO_MAX_HEIGHT = "video_max_height"
        const val COMPRESS_ON_SAVE = "compress_on_save"
        const val AUTO_BACKUP = "auto_backup"
        const val AUTO_BACKUP_FOLDER = "auto_backup_folder"
        const val AUTO_BACKUP_KEEP = "auto_backup_keep"
        const val AUTO_BACKUP_HOURS = "auto_backup_hours"
        const val AUTO_BACKUP_LAST_AT = "auto_backup_last_at"
        const val AUTO_BACKUP_LAST_ERROR = "auto_backup_last_error"
        const val LIBRARY_SORT = "library_sort"
        const val LIBRARY_GRID = "library_grid"
        const val LIBRARY_FAV = "library_fav_only"
        const val LIBRARY_ARCHIVED = "library_archived_only"
        const val LIBRARY_INCOMPLETE = "library_incomplete_only"
        const val LIBRARY_NETWORK = "library_network"
        const val LIBRARY_TAG = "library_tag_id"
        const val LIBRARY_CAT = "library_category_id"
    }
}
