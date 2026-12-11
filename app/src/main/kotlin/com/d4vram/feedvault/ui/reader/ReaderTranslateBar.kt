package com.d4vram.feedvault.ui.reader

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.R
import com.d4vram.feedvault.translate.Languages
import com.d4vram.feedvault.ui.components.FvIcon

/** Nombre de un idioma en el idioma de la interfaz («francés»). */
@Composable
fun languageName(code: String): String = Languages.displayName(code, LocalConfiguration.current.locales[0])

/**
 * «Traducir» encima del texto del post y, traducido, «Traducido del francés al español · Mostrar original».
 * Los dos idiomas se tocan para cambiarlos.
 */
@Composable
fun TranslateBar(text: String, state: TranslateState, tr: ReaderTranslation) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            state.downloading -> {
                val progress = tr.progress.collectAsStateWithLifecycle(null).value
                Text(stringResource(R.string.translate_downloading), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                if (progress == null || progress.total == 0L) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = tr::cancelDownload) { Text(stringResource(R.string.action_cancel)) }
            }
            state.busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.translate_working), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            }
            state.showing && state.from != null && state.to != null -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                FvIcon(R.drawable.ic_translate, null, tint = cs.primary, size = 18.dp)
                Text(stringResource(R.string.translate_from), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                LanguageChip(state.from) { tr.pick(LanguageSide.SOURCE) }
                Text(stringResource(R.string.translate_to), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                LanguageChip(state.to) { tr.pick(LanguageSide.TARGET) }
                TextButton(onClick = tr::showOriginal) { Text(stringResource(R.string.translate_show_original)) }
            }
            else -> TextButton(onClick = { tr.translate(text) }) {
                FvIcon(R.drawable.ic_translate, null, tint = cs.primary, size = 18.dp)
                Text(stringResource(if (state.translated != null) R.string.translate_show_translation else R.string.translate_action), Modifier.padding(start = 8.dp))
            }
        }
        state.problem?.let { problem ->
            val message = when (problem) {
                TranslateProblem.OFFLINE -> stringResource(R.string.translate_offline)
                TranslateProblem.NO_MODEL -> stringResource(R.string.translate_no_model, languageName(state.from.orEmpty()), languageName(state.to.orEmpty()))
                TranslateProblem.SAME_LANGUAGE -> stringResource(R.string.translate_same_language, languageName(state.to.orEmpty()))
                TranslateProblem.DOWNLOAD_FAILED -> stringResource(R.string.translate_download_failed)
                TranslateProblem.FAILED -> stringResource(R.string.translate_failed)
            }
            Text(message, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            // Detectado mal (p. ej. un tuit corto): cambiar el idioma de origen lo arregla.
            if (problem == TranslateProblem.SAME_LANGUAGE || problem == TranslateProblem.NO_MODEL) {
                TextButton(onClick = { tr.pick(LanguageSide.SOURCE) }) { Text(stringResource(R.string.translate_change_source)) }
            }
        }
    }

    state.offer?.let { pairs ->
        val size = Formatter.formatShortFileSize(LocalContext.current, state.offerBytes)
        val locale = LocalConfiguration.current.locales[0]
        AlertDialog(
            onDismissRequest = tr::dismissOffer,
            title = { Text(stringResource(R.string.translate_download_title)) },
            text = { Text(stringResource(R.string.translate_download_body, Languages.describe(pairs, locale), size)) },
            confirmButton = { TextButton(onClick = tr::acceptDownload) { Text(stringResource(R.string.translate_download_action)) } },
            dismissButton = { TextButton(onClick = tr::dismissOffer) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    state.picking?.let { side ->
        AlertDialog(
            onDismissRequest = tr::dismissPicker,
            title = { Text(stringResource(if (side == LanguageSide.SOURCE) R.string.translate_pick_source else R.string.translate_pick_target)) },
            text = {
                val names = state.languages.map { it to languageName(it) }.sortedBy { it.second }
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(names, key = { it.first }) { (code, name) ->
                        TextButton(onClick = { tr.choose(code) }, modifier = Modifier.fillMaxWidth()) {
                            Text(name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = tr::dismissPicker) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun LanguageChip(code: String, onClick: () -> Unit) = AssistChip(
    onClick = onClick,
    label = { Text(languageName(code)) },
    trailingIcon = { FvIcon(R.drawable.ic_arrow_drop_down, null, size = 18.dp) },
)
