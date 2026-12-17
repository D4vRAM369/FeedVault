package com.d4vram.feedvault.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.R
import com.d4vram.feedvault.save.RescueSchedule
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.marea.MareaReminder
import com.d4vram.feedvault.ui.theme.FeedVaultText

/** Ajustes → Rescatado (D-074): los dos interruptores y qué ve cada red. Los dos apagados por defecto. */
@Composable
fun RescueSettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val settings = container.settings
    val rescue by settings.rescue.collectAsStateWithLifecycle()
    // Sin permiso el repaso funciona igual (sello y filtro); solo falta el aviso.
    val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Row(Modifier.height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FvIconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, tint = cs.onSurface)
            Text(stringResource(R.string.rescue_title), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            SwitchRow(R.string.settings_rescue_on_open, stringResource(R.string.settings_rescue_on_open_body), rescue.onOpen, enabled = true) {
                settings.setRescue(rescue.copy(onOpen = it))
            }
            SwitchRow(R.string.settings_rescue_weekly, stringResource(R.string.settings_rescue_weekly_body), rescue.weekly, enabled = true) { on ->
                settings.setRescue(rescue.copy(weekly = on))
                RescueSchedule.apply(context, on)
                if (on && !MareaReminder.canNotify(context) && android.os.Build.VERSION.SDK_INT >= 33) {
                    askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            Text(
                stringResource(R.string.settings_rescue_privacy), Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = FeedVaultText.meta, color = cs.onSurfaceVariant,
            )
        }
    }
}
