package com.d4vram.feedvault

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Appearance(val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = false)

/** Aviso diario de Marea: apagado por defecto (RF-17); [minuteOfDay] 0…1439, 9:00 por defecto. */
/** Vídeos: [download] apagado = nunca se bajan; [wifiOnly] = con datos móviles se dejan para luego (D-028). */
data class VideoSettings(val download: Boolean = true, val wifiOnly: Boolean = false)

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
        const val ONBOARDING = "onboarding_done"
        const val MAREA_DAY = "marea_day"
        const val MAREA_IDS = "marea_ids"
        const val REMINDER = "marea_reminder"
        const val REMINDER_AT = "marea_reminder_at"
        const val VIDEO_DOWNLOAD = "video_download"
        const val VIDEO_WIFI_ONLY = "video_wifi_only"
    }
}
