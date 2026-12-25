package com.d4vram.feedvault.ui.components

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R

/**
 * «Novedades de FeedVault 1.6.0»: se enseña una vez tras actualizar. Los textos son los `whats_new_*` de
 * strings.xml (idioma del móvil); al sacar versión se reescriben (y casan con las notas de fastlane).
 */
@Composable
fun WhatsNewDialog(version: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.whats_new_title, version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Lo corregido, arriba: «Nuevo» acumula lo de toda la serie 2.x y lo dejaba enterrado.
                Section(R.string.whats_new_fixed, R.array.whats_new_fixed)
                Section(R.string.whats_new_new, R.array.whats_new_new)
                Section(R.string.whats_new_improved, R.array.whats_new_improved)
                Notice()
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_ok)) } },
    )
}

private const val TELEGRAM = "https://t.me/D4vRAM369"
private const val ISSUES = "https://github.com/D4vRAM369/FeedVault/issues"

/** «AVISO: si encuentras un problema… contacta por Telegram o abre un Issue en GitHub», con los dos enlaces. */
@Composable
private fun Notice() {
    val telegram = stringResource(R.string.whats_new_notice_telegram)
    val github = stringResource(R.string.whats_new_notice_github)
    val text = stringResource(R.string.whats_new_notice, telegram, github)
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val label = stringResource(R.string.whats_new_notice_label)
    val annotated = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(label) }
        append(" ")
        val offset = length
        append(text)
        // Los nombres de los enlaces van dentro de la frase traducida: se buscan para marcarlos.
        for ((name, url) in listOf(telegram to TELEGRAM, github to ISSUES)) {
            val start = text.indexOf(name).takeIf { it >= 0 }?.plus(offset) ?: -1
            if (start >= 0) addLink(LinkAnnotation.Url(url, link), start, start + name.length)
        }
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
        Text(annotated, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** Un apartado («Nuevo»…) con sus puntos; vacío = no se pinta. */
@Composable
private fun Section(@StringRes title: Int, @ArrayRes items: Int) {
    val lines = stringArrayResource(items)
    if (lines.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
    }
}
