package com.d4vram.feedvault.ui.components

import androidx.annotation.DrawableRes
import com.d4vram.feedvault.R

/** Los 12 iconos de categoría del diseño. Se guardan por nombre en `Category.icon`. */
val CATEGORY_ICONS: List<Pair<String, Int>> = listOf(
    "menu_book" to R.drawable.ic_menu_book,
    "sailing" to R.drawable.ic_sailing,
    "draw" to R.drawable.ic_draw,
    "skillet" to R.drawable.ic_skillet,
    "school" to R.drawable.ic_school,
    "eco" to R.drawable.ic_eco,
    "chair" to R.drawable.ic_chair,
    "terminal" to R.drawable.ic_terminal,
    "music_note" to R.drawable.ic_music_note,
    "fitness_center" to R.drawable.ic_fitness_center,
    "lightbulb" to R.drawable.ic_lightbulb,
    "bookmark" to R.drawable.ic_bookmark,
)

/** Icono de una categoría; desconocido → marcador. «Sin ordenar» usa [R.drawable.ic_inbox]. */
@DrawableRes
fun categoryIcon(name: String?): Int = CATEGORY_ICONS.firstOrNull { it.first == name }?.second ?: R.drawable.ic_bookmark
