package com.d4vram.feedvault.ui.marea

import com.d4vram.feedvault.AppSettings
import com.d4vram.feedvault.data.HighlightDao
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.model.Network
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.flow.first

/**
 * Resumen semanal (D-078): lo que pasó en tu archivo una semana, solo con lo que la base de datos ya guarda
 * (sin cambio de esquema). Semana del idioma (lunes–domingo en español). Sin rachas ni puntos.
 */
data class WeekSummary(
    val start: LocalDate,
    val end: LocalDate,
    /** Guardados de la semana por red, de más a menos. */
    val savedByNetwork: List<Pair<Network, Int>>,
    /** Posts antiguos (guardados antes de la semana) que se abrieron en ella, en el lector o en Marea. */
    val reopened: Int,
    val highlights: Int,
    /** Posts que desaparecieron de su red esta semana (Rescatado). */
    val rescued: List<Post>,
    /** Guardados en esta misma semana del año pasado (hasta 3). */
    val yearAgo: List<Post>,
) {
    val saved: Int get() = savedByNetwork.sumOf { it.second }
    val isEmpty: Boolean get() = saved == 0 && reopened == 0 && highlights == 0 && rescued.isEmpty() && yearAgo.isEmpty()

    companion object {
        /**
         * Último día de la semana que cuenta el resumen: hoy si hoy cierra la semana (el domingo, en español),
         * si no el último día de la semana pasada. Así el aviso del domingo y la tarjeta del lunes hablan de la misma.
         */
        fun lastWeekEnd(today: LocalDate, firstDay: DayOfWeek): LocalDate =
            today.with(TemporalAdjusters.previousOrSame(firstDay.minus(1)))

        /** Lógica pura (con tests). [library] = lo no archivado ni en la papelera; [highlightTimes] = createdAt de cada subrayado. */
        fun of(library: List<Post>, highlightTimes: List<Long>, end: LocalDate, zone: ZoneId): WeekSummary {
            val start = end.minusDays(6)
            val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
            val to = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val lastYearFrom = start.minusYears(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val lastYearTo = end.plusDays(1).minusYears(1).atStartOfDay(zone).toInstant().toEpochMilli()
            fun Long?.inWeek() = this != null && this >= from && this < to
            return WeekSummary(
                start = start,
                end = end,
                savedByNetwork = library.filter { it.savedAt.inWeek() }.groupingBy { it.network }.eachCount()
                    .entries.sortedByDescending { it.value }.map { it.key to it.value },
                // Guardar un post también lo «abre»: solo cuenta lo que ya estaba antes de la semana.
                reopened = library.count { it.lastSeenAt.inWeek() && it.savedAt < from },
                highlights = highlightTimes.count { it.inWeek() },
                rescued = library.filter { it.goneAt.inWeek() },
                yearAgo = library.filter { it.savedAt in lastYearFrom until lastYearTo }.sortedBy { it.savedAt }.take(3),
            )
        }

        /**
         * El resumen de la semana que toca hoy. «Volviste a abrir» sale de la última apertura de cada post, que
         * la semana siguiente se pisa: una vez cerrada la semana, la cifra se congela la primera vez que se calcula.
         * ponytail: si esa primera vez llega días después, lo reabierto entre medias ya no cuenta; un registro por
         * apertura (Room) lo haría exacto.
         */
        suspend fun load(dao: PostDao, highlights: HighlightDao, settings: AppSettings, today: LocalDate, zone: ZoneId, firstDay: DayOfWeek): WeekSummary {
            val end = lastWeekEnd(today, firstDay)
            val raw = of(dao.observeLibrary().first().map { it.post }, highlights.all().map { it.highlight.createdAt }, end, zone)
            if (today == end) return raw // la semana aún no ha acabado: en vivo
            val frozen = settings.weekReopened(end) ?: raw.reopened.also { settings.setWeekReopened(end, it) }
            return raw.copy(reopened = frozen)
        }
    }
}
