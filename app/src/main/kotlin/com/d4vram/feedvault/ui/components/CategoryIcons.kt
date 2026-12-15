package com.d4vram.feedvault.ui.components

import androidx.annotation.DrawableRes
import com.d4vram.feedvault.R

/** Iconos de categoría: dibujo vectorial, clave persistida y nombre accesible. */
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
    Triple("archive", R.drawable.ic_archive, R.string.icon_archive),
    Triple("chat", R.drawable.ic_chat_bubble, R.string.icon_chat),
    Triple("code", R.drawable.ic_code, R.string.icon_code),
    Triple("dashboard", R.drawable.ic_dashboard, R.string.icon_dashboard),
    Triple("edit_note", R.drawable.ic_edit_note, R.string.icon_edit_note),
    Triple("favorite", R.drawable.ic_favorite, R.string.icon_favorite),
    Triple("folder", R.drawable.ic_folder_open, R.string.icon_folder),
    Triple("history", R.drawable.ic_history, R.string.icon_history),
    Triple("link", R.drawable.ic_link, R.string.icon_link),
    Triple("shield", R.drawable.ic_shield_lock, R.string.icon_shield),
    Triple("touch", R.drawable.ic_touch_app, R.string.icon_touch),
    Triple("upload", R.drawable.ic_upload, R.string.icon_upload),
    Triple("agenda", R.drawable.ic_view_agenda, R.string.icon_agenda),
    Triple("hidden", R.drawable.ic_visibility_off, R.string.icon_hidden),
    Triple("search", R.drawable.ic_zoom_in, R.string.icon_search),
    Triple("people", R.drawable.ic_no_accounts, R.string.icon_people),
    Triple("alert", R.drawable.ic_priority_high, R.string.icon_alert),
    Triple("camera", R.drawable.ic_camera, R.string.icon_camera),
    Triple("movie", R.drawable.ic_movie, R.string.icon_movie),
    Triple("headphones", R.drawable.ic_headphones, R.string.icon_headphones),
    Triple("coffee", R.drawable.ic_coffee, R.string.icon_coffee),
    Triple("suitcase", R.drawable.ic_suitcase, R.string.icon_suitcase),
    Triple("globe", R.drawable.ic_globe, R.string.icon_globe),
    Triple("dice", R.drawable.ic_dice, R.string.icon_dice),
    Triple("gamepad", R.drawable.ic_gamepad, R.string.icon_gamepad),
    Triple("news", R.drawable.ic_news, R.string.icon_news),
    Triple("mountain", R.drawable.ic_mountain, R.string.icon_mountain),
    Triple("paw", R.drawable.ic_paw, R.string.icon_paw),
    Triple("robot", R.drawable.ic_robot, R.string.icon_robot),
    Triple("wallet", R.drawable.ic_wallet, R.string.icon_wallet),
    Triple("car", R.drawable.ic_car, R.string.icon_car),
    Triple("science", R.drawable.ic_science, R.string.icon_science),
    Triple("palette", R.drawable.ic_palette, R.string.icon_palette),
    Triple("star", R.drawable.ic_star, R.string.icon_star),
    Triple("home", R.drawable.ic_home, R.string.icon_home),
    Triple("planet", R.drawable.ic_planet, R.string.icon_planet),
)

/** Icono de una categoría; desconocido → marcador. «Sin ordenar» usa [R.drawable.ic_inbox]. */
@DrawableRes
fun categoryIcon(name: String?): Int = CATEGORY_ICONS.firstOrNull { it.first == name }?.second ?: R.drawable.ic_bookmark
