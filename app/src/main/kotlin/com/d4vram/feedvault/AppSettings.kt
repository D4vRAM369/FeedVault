package com.d4vram.feedvault

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Appearance(val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = false)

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
    }
}
