package com.d4vram.feedvault

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Fuente de «Tu nota». SANS por defecto: la cursiva serif era bonita pero poco legible (2026-12-09). */
enum class NoteFont { SANS, SERIF, ITALIC, MONO }

data class Appearance(val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = false, val noteFont: NoteFont = NoteFont.SANS)

/** Vídeos: [download] apagado = nunca se bajan; [wifiOnly] = con datos móviles se dejan para luego (D-028). */
data class VideoSettings(val download: Boolean = true, val wifiOnly: Boolean = false)

/** Compresión: [maxHeight] tope de los vídeos que baja yt-dlp (720/480/360); [onSave] = recomprimir a HEVC al guardar. */
data class CompressionSettings(val maxHeight: Int = 720, val onSave: Boolean = false) {
    companion object { val HEIGHTS = listOf(720, 480, 360) }
}

/** Aviso diario de Marea: apagado por defecto (RF-17); [minuteOfDay] 0…1439, 9:00 por defecto. */
data class Reminder(val enabled: Boolean = false, val minuteOfDay: Int = 9 * 60)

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

    private val _reminder = MutableStateFlow(Reminder(prefs.getBoolean(REMINDER, false), prefs.getInt(REMINDER_AT, 9 * 60)))
    val reminder: StateFlow<Reminder> = _reminder.asStateFlow()

    fun setReminder(value: Reminder) {
        prefs.edit().putBoolean(REMINDER, value.enabled).putInt(REMINDER_AT, value.minuteOfDay).apply()
        _reminder.value = value
    }

    private val _video = MutableStateFlow(VideoSettings(prefs.getBoolean(VIDEO_DOWNLOAD, true), prefs.getBoolean(VIDEO_WIFI_ONLY, false)))
    val video: StateFlow<VideoSettings> = _video.asStateFlow()

    fun setVideo(value: VideoSettings) {
        prefs.edit().putBoolean(VIDEO_DOWNLOAD, value.download).putBoolean(VIDEO_WIFI_ONLY, value.wifiOnly).apply()
        _video.value = value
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

    var onboardingDone: Boolean
        get() = prefs.getBoolean(ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(ONBOARDING, value).apply()

    /** La marea del día se fija al abrirla la primera vez: abrir un post no la reordena. */
    fun mareaFor(day: LocalDate): List<Long>? {
        if (prefs.getString(MAREA_DAY, null) != day.toString()) return null
        return prefs.getString(MAREA_IDS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }

    fun setMarea(day: LocalDate, ids: List<Long>) =
        prefs.edit().putString(MAREA_DAY, day.toString()).putString(MAREA_IDS, ids.joinToString(",")).apply()

    private companion object {
        const val THEME = "theme"
        const val DYNAMIC = "dynamic_color"
        const val NOTE_FONT = "note_font"
        const val ONBOARDING = "onboarding_done"
        const val MAREA_DAY = "marea_day"
        const val MAREA_IDS = "marea_ids"
        const val REMINDER = "marea_reminder"
        const val REMINDER_AT = "marea_reminder_at"
        const val VIDEO_DOWNLOAD = "video_download"
        const val VIDEO_WIFI_ONLY = "video_wifi_only"
        const val VIDEO_MAX_HEIGHT = "video_max_height"
        const val COMPRESS_ON_SAVE = "compress_on_save"
    }
}
