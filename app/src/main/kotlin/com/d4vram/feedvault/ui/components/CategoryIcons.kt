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
    // 2026-12-16: más temas (Material Symbols Rounded). Solo se añaden al final: la clave se guarda en Room.
    Triple("tv", R.drawable.ic_tv, R.string.icon_tv),
    Triple("live_tv", R.drawable.ic_live_tv, R.string.icon_live_tv),
    Triple("computer", R.drawable.ic_computer, R.string.icon_computer),
    Triple("desktop_windows", R.drawable.ic_desktop_windows, R.string.icon_desktop_windows),
    Triple("smartphone", R.drawable.ic_smartphone, R.string.icon_smartphone),
    Triple("memory", R.drawable.ic_memory, R.string.icon_memory),
    Triple("developer_board", R.drawable.ic_developer_board, R.string.icon_developer_board),
    Triple("auto_stories", R.drawable.ic_auto_stories, R.string.icon_auto_stories),
    Triple("article", R.drawable.ic_article, R.string.icon_article),
    Triple("psychology", R.drawable.ic_psychology, R.string.icon_psychology),
    Triple("history_edu", R.drawable.ic_history_edu, R.string.icon_history_edu),
    Triple("self_improvement", R.drawable.ic_self_improvement, R.string.icon_self_improvement),
    Triple("medication", R.drawable.ic_medication, R.string.icon_medication),
    Triple("spa", R.drawable.ic_spa, R.string.icon_spa),
    Triple("sentiment_very_satisfied", R.drawable.ic_sentiment_very_satisfied, R.string.icon_sentiment_very_satisfied),
    Triple("theater_comedy", R.drawable.ic_theater_comedy, R.string.icon_theater_comedy),
    Triple("forum", R.drawable.ic_forum, R.string.icon_forum),
    Triple("campaign", R.drawable.ic_campaign, R.string.icon_campaign),
    Triple("bolt", R.drawable.ic_bolt, R.string.icon_bolt),
    Triple("event", R.drawable.ic_event, R.string.icon_event),
    Triple("calendar_month", R.drawable.ic_calendar_month, R.string.icon_calendar_month),
    Triple("lock", R.drawable.ic_lock, R.string.icon_lock),
    Triple("child_care", R.drawable.ic_child_care, R.string.icon_child_care),
    Triple("rocket_launch", R.drawable.ic_rocket_launch, R.string.icon_rocket_launch),
)

/** Icono de una categoría; desconocido → marcador. «Sin ordenar» usa [R.drawable.ic_inbox]. */
@DrawableRes
fun categoryIcon(name: String?): Int = CATEGORY_ICONS.firstOrNull { it.first == name }?.second ?: R.drawable.ic_bookmark

/**
 * Temas del selector de iconos: título y claves de [CATEGORY_ICONS], en el orden en que se muestran.
 * Solo afecta a cómo se ve el selector (en Room se guarda la clave). Cada clave va en un único tema.
 */
val CATEGORY_ICON_GROUPS: List<Pair<Int, List<String>>> = listOf(
    R.string.icon_group_fun to listOf("movie", "tv", "live_tv", "music_note", "headphones", "gamepad", "dice", "camera", "draw", "palette", "star"),
    R.string.icon_group_tech to listOf("computer", "desktop_windows", "smartphone", "memory", "developer_board", "terminal", "code", "robot"),
    R.string.icon_group_learn to listOf("menu_book", "auto_stories", "article", "news", "school", "science", "psychology", "history_edu", "lightbulb", "edit_note"),
    R.string.icon_group_health to listOf("fitness_center", "self_improvement", "medication", "spa", "favorite", "eco"),
    R.string.icon_group_home to listOf("home", "chair", "skillet", "coffee", "paw", "child_care", "wallet", "car"),
    R.string.icon_group_travel to listOf("sailing", "suitcase", "globe", "mountain", "planet", "rocket_launch"),
    R.string.icon_group_social to listOf("chat", "forum", "campaign", "people", "sentiment_very_satisfied", "theater_comedy"),
    R.string.icon_group_organize to listOf(
        "bookmark", "folder", "archive", "dashboard", "agenda", "calendar_month", "event", "history", "link",
        "upload", "search", "touch", "hidden", "lock", "shield", "alert", "bolt",
    ),
)
