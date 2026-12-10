package com.d4vram.feedvault.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.ui.reader.MarkdownText
import com.d4vram.feedvault.update.Release
import com.d4vram.feedvault.update.UpdateProblem
import com.d4vram.feedvault.update.UpdateState

/**
 * «FeedVault X.Y.Z disponible»: el changelog de la release en un recuadro desplazable y «Actualizar» / «Más tarde».
 * Mientras descarga, barra de progreso; si algo falla, el motivo y «Reintentar».
 */
@Composable
fun UpdateDialog(release: Release, state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val busy = state is UpdateState.Downloading || state is UpdateState.Installing
    AlertDialog(
        // Tocar fuera o «atrás» = «Más tarde»; con la descarga en marcha no se cierra.
        onDismissRequest = { if (!busy) onLater() },
        title = { Text(stringResource(R.string.update_title, release.version)) },
        text = {
            Column {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp)
                        .background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState()).padding(12.dp),
                ) {
                    MarkdownText(release.changelog, MaterialTheme.typography.bodyMedium)
                }
                when (state) {
                    is UpdateState.Downloading -> {
                        Text(stringResource(R.string.update_downloading, state.percent), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    UpdateState.Installing -> Text(stringResource(R.string.update_installing), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    is UpdateState.Failed -> Text(
                        stringResource(problemText.getValue(state.problem)), Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = cs.error,
                    )
                    UpdateState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onUpdate, enabled = !busy) {
                Text(stringResource(if (state is UpdateState.Failed) R.string.update_retry else R.string.update_install))
            }
        },
        dismissButton = { TextButton(onClick = onLater, enabled = !busy) { Text(stringResource(R.string.update_later)) } },
    )
}

private val problemText = mapOf(
    UpdateProblem.NETWORK to R.string.update_failed_network,
    UpdateProblem.CORRUPT to R.string.update_failed_corrupt,
    UpdateProblem.SIGNATURE to R.string.update_failed_signature,
    UpdateProblem.INSTALL to R.string.update_failed_install,
)
