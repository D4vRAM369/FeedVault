package com.d4vram.feedvault.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatDate
import com.d4vram.feedvault.ui.theme.FeedVaultText

/** Sello del lector (D-074): el original ya no está en su red, pero la copia sí. Color primario. */
@Composable
fun RescuedSeal(network: Network, goneAt: Long, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(cs.primaryContainer, RoundedCornerShape(16.dp)).padding(14.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("🛟", style = MaterialTheme.typography.titleLarge)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.rescue_title), style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer)
            Text(stringResource(R.string.rescue_seal_body, network.displayName()), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer)
            Text(stringResource(R.string.rescue_seal_since, formatDate(goneAt)), style = FeedVaultText.meta, color = cs.onPrimaryContainer)
        }
    }
}

/** Insignia pequeña para tarjetas y Marea. */
@Composable
fun RescuedBadge() {
    val cs = MaterialTheme.colorScheme
    Text(
        "🛟 " + stringResource(R.string.rescue_title), style = MaterialTheme.typography.labelSmall, color = cs.onPrimaryContainer,
        modifier = Modifier.background(cs.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
