package com.d4vram.feedvault.ui.components

import androidx.annotation.DrawableRes
import com.d4vram.feedvault.R

/** Los 12 iconos de categoría del diseño: (nombre guardado en `Category.icon`, dibujo, nombre para TalkBack). */
val CATEGORY_ICONS: List<Triple<String, Int, Int>> = listOf(
    Triple("menu_book", R.drawable.ic_menu_book, R.string.icon_menu_book),
    Triple("sailing", R.drawable.ic_sailing, R.string.icon_sailing),
    Triple("draw", R.drawable.ic_draw, R.string.icon_draw),
    Triple("skillet", R.drawable.ic_skillet, R.string.icon_skillet),
    Triple("school", R.drawable.ic_school, R.string.icon_school),
    Triple("eco", R.drawable.ic_eco, R.string.icon_eco),
    Triple("chair", R.drawable.ic_chair, R.string.icon_chair),
    Triple("terminal", R.drawable.ic_terminal, R.string.icon_terminal),
    Triple("music_note", R.drawable.ic_music_note, R.string.icon_music_note),
    Triple("fitness_center", R.drawable.ic_fitness_center, R.string.icon_fitness_center),
    Triple("lightbulb", R.drawable.ic_lightbulb, R.string.icon_lightbulb),
    Triple("bookmark", R.drawable.ic_bookmark, R.string.icon_bookmark),
)

/** Icono de una categoría; desconocido → marcador. «Sin ordenar» usa [R.drawable.ic_inbox]. */
@DrawableRes
fun categoryIcon(name: String?): Int = CATEGORY_ICONS.firstOrNull { it.first == name }?.second ?: R.drawable.ic_bookmark
