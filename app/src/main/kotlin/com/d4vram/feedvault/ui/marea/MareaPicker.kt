package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.data.HighlightWithPost
import com.d4vram.feedvault.data.Post
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.random.Random

/** De qué se nutre Marea (G). Se guarda por nombre: no renombrar valores, sí añadir. */
enum class MareaMode {
    /** Todo, con el sorteo ponderado de siempre. */
    BALANCED,
    /** Solo lo que nunca se reabrió. */
    FORGOTTEN,
    /** Solo favoritos. */
    FAVORITES,
}

/**
 * Ajustes de Marea: [size] posts al día (M5), [restDays] días que reposa lo guardado antes de poder volver (F),
 * [mode] (G) y [excluded] categorías que nunca entran (M4, E). Cambiar cualquiera rehace la marea de hoy.
 */
data class MareaConfig(
    val size: Int = MareaPicker.DAILY,
    val restDays: Int = 1,
    val mode: MareaMode = MareaMode.BALANCED,
    val excluded: Set<Long> = emptySet(),
) {
    /** Algo distinto de lo de fábrica además de la cantidad: explica una marea vacía. */
    val narrowed: Boolean get() = restDays != 1 || mode != MareaMode.BALANCED || excluded.isNotEmpty()
}

/**
 * La selección diaria de Marea. Lógica pura (con tests): mismo día + mismos posts = misma marea.
 *
 * - Fuera: lo archivado («soltado») y lo que aún reposa (guardado hace menos de [MareaConfig.restDays] días; 1 = hoy).
 * - Fuera: las categorías excluidas y, según [MareaConfig.mode], lo ya reabierto o lo que no es favorito.
 * - Fuera también lo aplazado con «Otra vez más tarde» hasta su día ([Post.snoozedUntil]).
 * - Primero, los aniversarios (guardado tal día como hoy en un año anterior); después, lo aplazado que ya toca.
 * - Después, un sorteo ponderado sin repetición: pesa más lo que lleva más días sin abrirse,
 *   y el doble si nunca se reabrió.
 */
object MareaPicker {
    const val DAILY = 7

    /** Cantidades que se pueden elegir en Ajustes (M5). */
    val SIZES = listOf(3, 7, 12)

    /** Reposo que se puede elegir en Ajustes (F): un día, una semana, un mes. */
    val REST_OPTIONS = listOf(1, 7, 30)

    /** Días que tarda en volver lo aplazado con un toque en «Más tarde». */
    const val SNOOZE_DAYS = 3

    /** Lo que se puede elegir manteniendo pulsado «Más tarde»: mañana, 3 días, una semana, un mes. */
    val SNOOZE_OPTIONS = listOf(1, 3, 7, 30)

    fun pick(posts: List<Post>, today: LocalDate, zone: ZoneId, config: MareaConfig = MareaConfig()): List<Long> {
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        // Reposo de 1 día = vale todo lo guardado antes de hoy; de 7 = antes de hace 6 días, y así.
        val restedBefore = today.minusDays(config.restDays - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
        val eligible = posts.filter {
            !it.archived && it.savedAt < restedBefore && !isSnoozed(it, startOfToday) && it.categoryId !in config.excluded &&
                when (config.mode) {
                    MareaMode.BALANCED -> true
                    MareaMode.FORGOTTEN -> it.openCount == 0
                    MareaMode.FAVORITES -> it.favorite
                }
        }
        val anniversaries = eligible.filter { isAnniversary(it.savedAt, today, zone) }.sortedBy { it.savedAt }
        // Lo que se pidió «más tarde» y ya toca: antes que el sorteo (el más antiguo primero), para que de verdad vuelva.
        val due = (eligible - anniversaries.toSet()).filter { it.snoozedUntil != null }.sortedBy { it.snoozedUntil }
        val rest = eligible - anniversaries.toSet() - due.toSet()
        // Efraimidis–Spirakis: clave = ln(u) / peso; las mayores ganan. Equivale a sacar bolas con peso, una a una.
        // Un número por post y día: el orden de la lista no cambia el resultado.
        val drawn = rest.map { it to ln(Random(today.toEpochDay() * 1_000_003 + it.id).nextDouble().coerceAtLeast(1e-12)) / weight(it, startOfToday) }
            .sortedByDescending { it.second }
            .map { it.first }
        return (anniversaries + due + drawn).take(config.size).map { it.id }
    }

    /**
     * «Traer otra marea»: otra tanda del mismo sorteo sin repetir lo que ya trajo hoy ([shown]).
     * Las claves no cambian, así que es lo que habría salido con una marea más grande.
     */
    fun more(posts: List<Post>, shown: Collection<Long>, today: LocalDate, zone: ZoneId, config: MareaConfig): List<Long> =
        pick(posts.filter { it.id !in shown }, today, zone, config)

    /** Frases que trae al día la Marea de subrayados (mockup 3A): pocas, para leerlas en un minuto. */
    const val HIGHLIGHTS_DAILY = 5

    /**
     * Marea de subrayados, con las mismas reglas que la de posts: fuera lo de hoy (reposa un día), lo aplazado que aún no
     * toca, lo de posts soltados y lo de categorías excluidas. Primero lo aplazado que ya toca; luego el sorteo ponderado
     * (pesa más lo que lleva más días sin verse; el doble si nunca volvió). Mismo día y mismos subrayados = misma marea.
     */
    fun pickHighlights(rows: List<HighlightWithPost>, today: LocalDate, zone: ZoneId, config: MareaConfig = MareaConfig()): List<Long> {
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val eligible = rows.filter { (h, post) ->
            !post.archived && post.trashedAt == null && post.categoryId !in config.excluded &&
                h.createdAt < startOfToday && (h.snoozedUntil ?: 0L) <= startOfToday
        }
        val due = eligible.filter { it.highlight.snoozedUntil != null }.sortedBy { it.highlight.snoozedUntil }
        val drawn = (eligible - due.toSet()).map { r ->
            val h = r.highlight
            val days = ((startOfToday - (h.lastSeenAt ?: h.createdAt)) / DAY_MS).coerceIn(1, 365).toDouble()
            val weight = if (h.lastSeenAt == null) days * 2 else days
            r to ln(Random(today.toEpochDay() * 1_000_033 + h.id).nextDouble().coerceAtLeast(1e-12)) / weight
        }.sortedByDescending { it.second }.map { it.first }
        return (due + drawn).take(HIGHLIGHTS_DAILY).map { it.highlight.id }
    }

    /** Aplazado y aún no es su día. */
    fun isSnoozed(post: Post, startOfToday: Long): Boolean = (post.snoozedUntil ?: return false) > startOfToday

    /** Inicio del día en que vuelve un post aplazado hoy: cuenta por días, no por horas (vuelve por la mañana). */
    fun snoozeUntil(today: LocalDate, zone: ZoneId, days: Int = SNOOZE_DAYS): Long =
        today.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Días sin tocarlo (desde la última apertura o, si nunca se abrió, desde que se guardó), 1…365; ×2 si nunca se reabrió. */
    fun weight(post: Post, now: Long): Double {
        val days = ((now - (post.lastSeenAt ?: post.savedAt)) / DAY_MS).coerceIn(1, 365).toDouble()
        return if (post.openCount == 0) days * 2 else days
    }

    fun isAnniversary(savedAt: Long, today: LocalDate, zone: ZoneId): Boolean {
        val saved = Instant.ofEpochMilli(savedAt).atZone(zone).toLocalDate()
        return saved.year < today.year && saved.month == today.month && saved.dayOfMonth == today.dayOfMonth
    }

    /** Años desde que se guardó (para la píldora «Guardado hace n años hoy»). */
    fun yearsAgo(savedAt: Long, today: LocalDate, zone: ZoneId): Int =
        today.year - Instant.ofEpochMilli(savedAt).atZone(zone).toLocalDate().year

    private const val DAY_MS = 24L * 60 * 60 * 1000
}
