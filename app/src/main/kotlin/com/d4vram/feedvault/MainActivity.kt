package com.d4vram.feedvault

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.d4vram.feedvault.ui.FeedVaultRoot
import com.d4vram.feedvault.ui.theme.FeedVaultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!stuckChecked) {
            // Una vez por proceso: los «guardando» que se quedaron sin trabajo vivo pasan a reintentables.
            stuckChecked = true
            val startedAt = System.currentTimeMillis()
            val saver = (application as FeedVaultApp).container.saveRepository
            lifecycleScope.launch { runCatching { saver.recoverStuck(startedAt) } }
        }
        val container = (application as FeedVaultApp).container
        // Solo al crear: al girar, el lector abierto lo recuerda el propio estado guardado.
        if (savedInstanceState == null) container.videoTool?.scheduleUpdates()
        val openPost = intent.getLongExtra(EXTRA_POST, -1L).takeIf { it > 0 && savedInstanceState == null }
        setContent {
            AppTheme(this, container.settings) {
                FeedVaultRoot(container, openPost, startOnMarea = intent.getBooleanExtra(EXTRA_MAREA, false) && savedInstanceState == null,
                    showRescued = intent.getBooleanExtra(EXTRA_RESCUED, false) && savedInstanceState == null)
            }
        }
    }

    companion object {
        private const val EXTRA_POST = "post_id"
        private const val EXTRA_MAREA = "open_marea"
        private const val EXTRA_RESCUED = "open_rescued"
        private var stuckChecked = false

        /** Abre FeedVault en la pestaña Marea (desde el aviso diario). */
        fun openMarea(context: Context): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_MAREA, true)

        /** Aviso semanal de Rescatado: la Biblioteca con el filtro «Rescatados». */
        fun openRescued(context: Context): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_RESCUED, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        /** Abre FeedVault con el lector de [postId] encima (desde la hoja de compartir). */
        fun openPost(context: Context, postId: Long): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_POST, postId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

/** Tema elegido en Ajustes (y los iconos de las barras del sistema a juego). */
@Composable
fun AppTheme(activity: ComponentActivity, settings: AppSettings, content: @Composable () -> Unit) {
    val appearance by settings.appearance.collectAsStateWithLifecycle()
    val dark = when (appearance.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    DisposableEffect(dark) {
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose {}
    }
    FeedVaultTheme(darkTheme = dark, dynamicColor = appearance.dynamicColor, noteFont = appearance.noteFont, appFont = appearance.appFont, content = content)
}
