package com.d4vram.feedvault.ui.reader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.d4vram.feedvault.R
import com.d4vram.feedvault.StoreCapabilities
import com.d4vram.feedvault.ui.components.FvIconButton
import com.d4vram.feedvault.ui.theme.MediaScrim
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Vídeo guardado, reproducido desde el archivo local (RF-11: funciona en modo avión).
 * No arranca solo: el usuario decide. El reproductor se libera al salir de la composición.
 * El botón de pantalla completa es el de Media3 (sale junto a la rueda de ajustes al darle un listener).
 */
@OptIn(UnstableApi::class) // setShowBuffering y el botón de pantalla completa son API inestable de media3
@Composable
fun LocalVideoPlayer(file: File, modifier: Modifier = Modifier, onShare: () -> Unit = {}) {
    val context = LocalContext.current
    val saveLabel = stringResource(R.string.reader_video_save_file)
    val speedLabel = stringResource(R.string.reader_video_speed)
    val toolsEnabled = StoreCapabilities.READER_MEDIA_TOOLS
    val saveFile = rememberSaveAsFile()
    val saveAsFile = { saveFile(file) }
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            playWhenReady = false
            prepare()
        }
    }
    var fullscreen by remember { mutableStateOf(false) }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = {
            PlayerView(it).apply {
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setFullscreenButtonClickListener { fullscreen = true }
                if (toolsEnabled) installSettingsMenu(this, player, saveLabel, speedLabel, saveAsFile)
            }
        },
        // Un reproductor solo se pinta en una vista a la vez: mientras está en pantalla completa, esta se suelta.
        update = { it.player = if (fullscreen) null else player },
        modifier = modifier,
    )
    if (fullscreen) FullscreenVideo(player, saveLabel, speedLabel, saveAsFile, onShare) { fullscreen = false }
}

/**
 * «Guardar como archivo…» para foto, GIF o vídeo (RF-32): el selector de Android elige carpeta y nombre,
 * y solo entonces se crea una copia fuera de FeedVault. La copia interna no se toca.
 * El archivo pendiente se guarda como ruta en `rememberSaveable`: si Android cierra la app mientras
 * el selector está abierto, al volver se sabe aún qué había que copiar.
 */
@Composable
fun rememberSaveAsFile(): (File) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.reader_media_exported)
    val failed = stringResource(R.string.reader_media_export_failed)
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(CreateDocumentFor()) { uri ->
        val file = pendingPath?.let(::File)
        pendingPath = null
        if (uri != null && file != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "w")!!.use { out -> file.inputStream().use { it.copyTo(out) } } }.isSuccess
            }
            if (!ok) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } // sin archivos a medias
            Toast.makeText(context, if (ok) saved else failed, Toast.LENGTH_SHORT).show()
        }
    }
    return { file -> pendingPath = file.path; launcher.launch(file) }
}

/**
 * Como `ActivityResultContracts.CreateDocument`, pero con el tipo MIME de cada archivo: el de AndroidX
 * lo fija al crear el lanzador, y aquí el mismo lanzador sirve para un JPEG, un PNG o un MP4.
 */
private class CreateDocumentFor : ActivityResultContract<File, Uri?>() {
    override fun createIntent(context: Context, input: File) = Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(mimeOf(input))
        .putExtra(Intent.EXTRA_TITLE, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == Activity.RESULT_OK }
}

/** Tipo MIME por la extensión (jpg, png, webp, gif, mp4, webm, mkv…). */
internal fun mimeOf(file: File): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"

/** Use Media3's existing lower gear, keeping playback speed beside the new file action. */
@OptIn(UnstableApi::class)
private fun installSettingsMenu(view: PlayerView, player: ExoPlayer, saveLabel: String, speedLabel: String, saveAsFile: () -> Unit) {
    val gear = view.findViewById<View>(androidx.media3.ui.R.id.exo_settings) ?: return
    gear.setOnClickListener {
        PopupMenu(view.context, gear).apply {
            menu.add(0, 1, 0, saveLabel)
            val speed = menu.addSubMenu(0, 2, 1, speedLabel)
            val rates = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
            rates.forEachIndexed { index, rate -> speed.add(0, 100 + index, index, "${rate}×") }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> { saveAsFile(); true }
                    in 100..105 -> { player.setPlaybackSpeed(rates[item.itemId - 100]); true }
                    else -> false
                }
            }
            show()
        }
    }
}

/**
 * El mismo reproductor (sigue por donde iba) en un diálogo negro sin barras del sistema.
 * Un vídeo horizontal pone la pantalla en horizontal mientras dura. MainActivity declara `configChanges`
 * de orientación y tamaño: girar no la recrea, así que el vídeo no vuelve a empezar.
 * (Girar solo la vista no vale: PlayerView pinta en una SurfaceView, que Compose no rota; error #29.)
 */
@OptIn(UnstableApi::class)
@Composable
private fun FullscreenVideo(player: ExoPlayer, saveLabel: String, speedLabel: String, saveAsFile: () -> Unit, onShare: () -> Unit, onExit: () -> Unit) {
    val activity = LocalActivity.current
    val toolsEnabled = StoreCapabilities.READER_MEDIA_TOOLS
    var landscape by remember { mutableStateOf(player.videoSize.width > player.videoSize.height) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { landscape = videoSize.width > videoSize.height }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    DisposableEffect(activity, landscape) {
        val before = activity?.requestedOrientation
        // SENSOR_LANDSCAPE: horizontal hacia el lado que el usuario gire el móvil.
        if (landscape) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { before?.let { activity?.requestedOrientation = it } }
    }
    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE // deslizar las enseña un momento
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose { }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        this.player = player
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setFullscreenButtonState(true) // el icono pasa a «salir de pantalla completa»
                        setFullscreenButtonClickListener { onExit() }
                        if (toolsEnabled) installSettingsMenu(this, player, saveLabel, speedLabel, saveAsFile)
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            if (toolsEnabled) FvIconButton(
                R.drawable.ic_share, stringResource(R.string.reader_share_media), onShare,
                tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).background(MediaScrim, androidx.compose.foundation.shape.CircleShape),
            )
        }
    }
}

/** Imagen a pantalla completa con zoom por pellizco y doble gesto de arrastre. */
@Composable
fun ZoomableImageDialog(file: File, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val state = rememberTransformableState { zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            offset = if (scale == 1f) Offset.Zero else offset + pan
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .transformable(state)
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
            FvIconButton(
                icon = R.drawable.ic_close,
                contentDescription = stringResource(R.string.action_close),
                onClick = onDismiss,
                tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).background(MediaScrim, androidx.compose.foundation.shape.CircleShape),
            )
        }
    }
}
