package com.d4vram.feedvault.ui.format

import android.content.Context
import android.text.format.Formatter
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.d4vram.feedvault.R
import com.d4vram.feedvault.model.Network
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/** Unidad del «hace…» compacto de las tarjetas («2 min», «3 mo», «1 yr»). */
enum class AgoUnit { NOW, MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS }

data class Ago(val unit: AgoUnit, val amount: Int)

/** Lógica pura (con tests): cuánto hace de `then` visto desde `now`, en la unidad más natural. */
fun relativeAgo(then: Long, now: Long): Ago {
    val minutes = TimeUnit.MILLISECONDS.toMinutes((now - then).coerceAtLeast(0))
    val days = minutes / (60 * 24)
    return when {
        minutes < 1 -> Ago(AgoUnit.NOW, 0)
        minutes < 60 -> Ago(AgoUnit.MINUTES, minutes.toInt())
        minutes < 60 * 24 -> Ago(AgoUnit.HOURS, (minutes / 60).toInt())
        days < 7 -> Ago(AgoUnit.DAYS, days.toInt())
        days < 35 -> Ago(AgoUnit.WEEKS, (days / 7).toInt())
        days < 365 -> Ago(AgoUnit.MONTHS, (days / 30).toInt().coerceIn(1, 11))
        else -> Ago(AgoUnit.YEARS, (days / 365).toInt())
    }
}

@PluralsRes
private fun AgoUnit.plural(): Int = when (this) {
    AgoUnit.NOW, AgoUnit.MINUTES -> R.plurals.ago_minutes
    AgoUnit.HOURS -> R.plurals.ago_hours
    AgoUnit.DAYS -> R.plurals.ago_days
    AgoUnit.WEEKS -> R.plurals.ago_weeks
    AgoUnit.MONTHS -> R.plurals.ago_months
    AgoUnit.YEARS -> R.plurals.ago_years
}

@Composable
fun agoText(then: Long, now: Long = System.currentTimeMillis()): String {
    val ago = relativeAgo(then, now)
    return if (ago.unit == AgoUnit.NOW) stringResource(R.string.ago_now) else pluralStringResource(ago.unit.plural(), ago.amount, ago.amount)
}

/** Fecha larga en el idioma del sistema («4 dic 2026»). */
fun formatDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

/** Tamaño corto y localizado («1,2 GB»). */
fun formatBytes(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

@Composable
fun formatBytes(bytes: Long): String = formatBytes(LocalContext.current, bytes)

/** Nombre visible de la red (la insignia lo pone en mayúsculas). Texto neutro: nunca logos. */
fun Network.displayName(): String = when (this) {
    Network.THREADS -> "Threads"
    Network.INSTAGRAM -> "Instagram"
    Network.X -> "X"
    Network.YOUTUBE -> "YouTube"
    Network.REDDIT -> "Reddit"
    Network.BLUESKY -> "Bluesky"
    Network.PINTEREST -> "Pinterest"
    Network.MASTODON -> "Mastodon"
    Network.QUORA -> "Quora"
    Network.TIKTOK -> "TikTok"
    Network.FACEBOOK -> "Facebook"
    Network.WEB -> "Web"
    Network.LOCAL -> "Local"
}

/** Iniciales del autor para el avatar («Marisol Ortega» → «MO»; «u/pepe» → «P»). */
fun initials(name: String?): String {
    val words = name.orEmpty().removePrefix("u/").removePrefix("@").split(' ', '_', '.').filter { it.isNotBlank() }
    return words.take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("").ifEmpty { "?" }
}
