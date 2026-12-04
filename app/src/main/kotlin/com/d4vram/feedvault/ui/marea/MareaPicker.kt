package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.data.Post
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.random.Random

/**
 * La selección diaria de Marea. Lógica pura (con tests): mismo día + mismos posts = misma marea.
 *
 * - Fuera: lo archivado («soltado») y lo guardado hoy (tiene que reposar al menos un día).
 * - Primero, los aniversarios (guardado tal día como hoy en un año anterior).
 * - Después, un sorteo ponderado sin repetición: pesa más lo que lleva más días sin abrirse,
 *   y el doble si nunca se reabrió.
 */
object MareaPicker {
    const val DAILY = 7

    fun pick(posts: List<Post>, today: LocalDate, zone: ZoneId, size: Int = DAILY): List<Long> {
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val eligible = posts.filter { !it.archived && it.savedAt < startOfToday }
        val anniversaries = eligible.filter { isAnniversary(it.savedAt, today, zone) }.sortedBy { it.savedAt }
        val rest = eligible - anniversaries.toSet()
        // Efraimidis–Spirakis: clave = ln(u) / peso; las mayores ganan. Equivale a sacar bolas con peso, una a una.
        // Un número por post y día: el orden de la lista no cambia el resultado.
        val drawn = rest.map { it to ln(Random(today.toEpochDay() * 1_000_003 + it.id).nextDouble().coerceAtLeast(1e-12)) / weight(it, startOfToday) }
            .sortedByDescending { it.second }
            .map { it.first }
        return (anniversaries + drawn).take(size).map { it.id }
    }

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
