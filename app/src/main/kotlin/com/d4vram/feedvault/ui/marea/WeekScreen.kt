package com.d4vram.feedvault.ui.marea

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.theme.FeedVaultText
import com.d4vram.feedvault.ui.theme.cappedScale
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields

/** «7 dic – 13 dic» en el idioma del móvil. */
@Composable
private fun weekRange(s: WeekSummary): String {
    val f = DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0])
    return "${f.format(s.start)} – ${f.format(s.end)}"
}

/**
 * Tarjeta del resumen en la primera página de Marea (mockup 5A). Compacta a propósito: comparte página con un post
 * y su portada se encoge para dejarle sitio. Tocarla abre «Tu semana»; la X la oculta hasta la semana siguiente.
 */
@Composable
fun WeekCard(summary: WeekSummary, onOpen: () -> Unit, onHide: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(cs.primaryContainer, RoundedCornerShape(20.dp)).clickable(onClick = onOpen)
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.week_card_label, weekRange(summary)).uppercase(), style = FeedVaultText.overline.cappedScale(), color = cs.onPrimaryContainer)
            Text(
                WeekNoticeSchedule.line(androidx.compose.ui.platform.LocalResources.current, summary), style = MaterialTheme.typography.bodyMedium.cappedScale(),
                color = cs.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        FvIconButton(R.drawable.ic_close, stringResource(R.string.week_hide), onHide, tint = cs.onPrimaryContainer)
    }
}

/** «Tu semana» (mockup 6): cifras, de qué redes guardaste, lo de hace un año y lo rescatado. */
@Composable
fun WeekScreen(container: AppContainer, open: (Long) -> Unit, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val firstDay = WeekFields.of(LocalConfiguration.current.locales[0]).firstDayOfWeek
    val summary by produceState<WeekSummary?>(null) {
        val zone = ZoneId.systemDefault()
        value = WeekSummary.load(container.postDao, container.highlightDao, container.settings, LocalDate.now(zone), zone, firstDay)
    }
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(start = 4.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.week_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            summary?.let { Text(weekRange(it), style = FeedVaultText.meta, color = cs.onSurfaceVariant) }
        }
        val s = summary
        if (s == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.isEmpty) {
                Text(stringResource(R.string.week_empty), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, modifier = Modifier.padding(4.dp))
                return@Column
            }
            // Cifras de dos en dos; Rescatados solo si hubo (con Rescatado apagado siempre sería 0).
            val kpis = listOfNotNull(
                s.saved to R.string.week_kpi_saved,
                s.reopened to R.string.week_kpi_reopened,
                s.highlights to R.string.week_kpi_highlights,
                (s.rescued.size to R.string.week_kpi_rescued).takeIf { s.rescued.isNotEmpty() },
            )
            kpis.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (n, label) -> Kpi(n, stringResource(label), Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
            if (s.saved > 0) Section(stringResource(R.string.week_networks)) {
                val max = s.savedByNetwork.first().second
                s.savedByNetwork.forEach { (network, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(network.displayName(), style = FeedVaultText.meta, modifier = Modifier.width(84.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(1f)) {
                            Box(Modifier.fillMaxWidth(n.toFloat() / max).height(8.dp).background(cs.primary, RoundedCornerShape(4.dp)))
                        }
                        Text(n.toString(), style = FeedVaultText.meta, color = cs.onSurfaceVariant)
                    }
                }
            }
            if (s.yearAgo.isNotEmpty()) Section(stringResource(R.string.week_year_ago)) { s.yearAgo.forEach { PostRow(it, open) } }
            if (s.rescued.isNotEmpty()) Section(stringResource(R.string.week_rescued_title)) { s.rescued.forEach { PostRow(it, open) } }
        }
    }
}

@Composable
private fun Kpi(n: Int, label: String, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.background(cs.surfaceContainerLow, RoundedCornerShape(16.dp)).padding(12.dp)) {
        Text(n.toString(), style = FeedVaultText.mareaTitle)
        Text(label, style = FeedVaultText.meta, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(cs.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = FeedVaultText.meta, color = cs.onSurfaceVariant)
        content()
    }
}

/** Un post de la lista: de qué va, de qué red y cuándo se guardó. Tocarlo abre el lector. */
@Composable
private fun PostRow(post: Post, open: (Long) -> Unit) {
    val what = post.title?.takeIf { it.isNotBlank() }
        ?: post.text?.takeIf { it.isNotBlank() }?.let(Markdown::plain)
        ?: post.canonicalUrl.substringAfter("://").substringBefore('/')
    Column(Modifier.fillMaxWidth().clickable { open(post.id) }.padding(vertical = 4.dp)) {
        Text(what, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${post.network.displayName()} · ${formatDate(post.savedAt)}", style = FeedVaultText.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
