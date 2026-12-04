package com.d4vram.feedvault.ui.search

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Búsquedas recientes, solo en este móvil. SharedPreferences y no DataStore: es una lista corta que no
 * justifica otra dependencia todavía; cuando lleguen los ajustes (fase 11) se migra junto a ellos.
 */
class RecentSearches(private val prefs: SharedPreferences, private val max: Int = 8) {
    private val _items = MutableStateFlow(read())
    val items: StateFlow<List<String>> = _items.asStateFlow()

    /** La más reciente arriba; repetir una búsqueda la sube (sin duplicar, sin distinguir mayúsculas). */
    fun add(query: String) {
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return
        write(listOf(q) + _items.value.filterNot { it.equals(q, ignoreCase = true) })
    }

    fun clear() = write(emptyList())

    private fun write(list: List<String>) {
        val trimmed = list.take(max)
        prefs.edit().putString(KEY, trimmed.joinToString(SEP)).apply()
        _items.value = trimmed
    }

    private fun read(): List<String> = prefs.getString(KEY, null)?.split(SEP)?.filter { it.isNotBlank() }.orEmpty()

    private companion object {
        const val KEY = "recent"
        const val SEP = "\n"
    }
}
