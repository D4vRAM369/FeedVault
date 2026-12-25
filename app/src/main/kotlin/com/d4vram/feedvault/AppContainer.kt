package com.d4vram.feedvault

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.d4vram.feedvault.data.FeedVaultDatabase
import com.d4vram.feedvault.data.OrganizeRepository
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.extract.BlueskyExtractor
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.extract.RedditExtractor
import com.d4vram.feedvault.extract.XExtractor
import com.d4vram.feedvault.extract.GenericExtractor
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.extract.InstagramExtractor
import com.d4vram.feedvault.extract.MastodonExtractor
import com.d4vram.feedvault.extract.ThreadsExtractor
import com.d4vram.feedvault.extract.PinterestExtractor
import com.d4vram.feedvault.save.MediaDownloader
import com.d4vram.feedvault.save.SaveRepository
import com.d4vram.feedvault.ui.search.RecentSearches
import java.io.File
import com.d4vram.feedvault.extract.RedditAuth

/**
 * Dependencias de la app, creadas a mano y sin librería de inyección.
 * Todo es `lazy`: nada se abre hasta que alguien lo usa (arranque rápido, tests que sustituyen piezas).
 */
class AppContainer(context: Context, registry: ExtractorRegistry? = null) {
    private val appContext = context.applicationContext
    private val mediaRoot by lazy { File(appContext.filesDir, "media") }
    /** Donde yt-dlp (fdroid) deja los vídeos antes de que MediaDownloader los mueva a [mediaRoot]. */
    private val videoToolDir by lazy { File(appContext.cacheDir, "ytdlp") }

    val db: FeedVaultDatabase by lazy {
        Room.databaseBuilder(appContext, FeedVaultDatabase::class.java, "feedvault.db")
            .addMigrations(*FeedVaultDatabase.MIGRATIONS).build()
    }
    val postDao by lazy { db.postDao() }
    val highlightDao by lazy { db.highlightDao() }

    // Uno por red; si no hay ninguno para la URL o falla, responde el genérico.
    val registry: ExtractorRegistry by lazy {
        registry ?: Http.client().let { http ->
            val own = listOf(XExtractor(http), RedditExtractor(http, auth = redditAuth(http)), BlueskyExtractor(http), MastodonExtractor(http), ThreadsExtractor(http), PinterestExtractor(http))
            // Instagram antes que yt-dlp: su página de incrustar es más rápida y también vale en play.
            ExtractorRegistry(listOf(InstagramExtractor(http)) + StoreCapabilities.videoExtractors(appContext, videoToolDir, ::videoPolicy) { settings.compression.value.maxHeight } + own, GenericExtractor(http))
        }
    }
    /** Sin client_id (builds de F-Droid, clones sin local.properties) no hay API: Reddit va por la vía anónima. */
    private fun redditAuth(http: okhttp3.OkHttpClient): RedditAuth? = BuildConfig.REDDIT_CLIENT_ID.takeIf { it.isNotBlank() }?.let {
        RedditAuth(
            http, it, appContext.getSharedPreferences("reddit", Context.MODE_PRIVATE),
            RedditAuth.userAgent(BuildConfig.VERSION_NAME, BuildConfig.REDDIT_USERNAME),
        )
    }
    val mediaDownloader by lazy {
        MediaDownloader(Http.client(), mediaRoot, muxer = com.d4vram.feedvault.save.AndroidAudioMuxer, localRoot = videoToolDir, videoPolicy = ::videoPolicy)
    }

    private fun videoPolicy(): com.d4vram.feedvault.save.VideoPolicy {
        val video = settings.video.value
        val metered = appContext.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false
        return when {
            video.wifiOnly && metered -> com.d4vram.feedvault.save.VideoPolicy.DEFER
            else -> com.d4vram.feedvault.save.VideoPolicy.DOWNLOAD
        }
    }
    /** yt-dlp (solo fdroid); null en play. */
    val videoTool by lazy { StoreCapabilities.videoTool(appContext) }
    /** Actualizador propio (D-047): solo en la build de GitHub; null en play y en la de F-Droid. */
    val updater by lazy { if (StoreCapabilities.SELF_UPDATE) com.d4vram.feedvault.update.AppUpdater(appContext, Http.client()) else null }
    val videoCompressor by lazy { com.d4vram.feedvault.save.VideoCompressor(appContext) }
    val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }
    /**
     * Para guardar lo compartido: vive lo que el proceso, no lo que la hoja. Si la hoja se cierra (abre la captura,
     * el usuario la descarta) con un segundo enlace a medio guardar, ese guardado termina igual.
     */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    /** Dos enlaces compartidos casi a la vez se guardan de uno en uno, en el orden en que llegaron. */
    val shareLock = kotlinx.coroutines.sync.Mutex()
    // ponytail: solo Reddit, la red con captura cuyos enlaces cortos se siguen aquí; el resto los resuelve ExtractWorker.
    // Con un registry inyectado (tests) no se sale a la red.
    private val shareLinks by lazy { if (registry == null) RedditExtractor(Http.client()) else null }
    val saveRepository by lazy {
        SaveRepository(postDao, workManager, mediaDownloader = { mediaDownloader }, resolveShortLink = { shareLinks?.resolveShareLink(it) })
    }
    /** Vídeos y fotos compartidos como archivo: se copian aquí y MediaDownloader los mueve a [mediaRoot]. */
    val sharedFilesDir: File get() = File(videoToolDir, "shared")
    val vaultRepository by lazy { VaultRepository(postDao, mediaRoot) }
    internal val storageCleanup by lazy { com.d4vram.feedvault.data.StorageCleanup(db, mediaRoot, appContext.cacheDir) }
    val organizeRepository by lazy { OrganizeRepository(postDao) }
    val backup by lazy {
        com.d4vram.feedvault.save.Backup(db, appContext.getDatabasePath("feedvault.db"), mediaRoot, appContext.cacheDir, BuildConfig.VERSION_NAME)
    }
    val transfer by lazy { com.d4vram.feedvault.save.Transfer(db, postDao) }
    val settings by lazy { AppSettings(appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)) }
    /** Rescatado: ¿sigue el original? Al abrir un post y en el repaso semanal. */
    val rescue by lazy {
        val check = com.d4vram.feedvault.save.OriginalCheck(Http.client())
        com.d4vram.feedvault.save.Rescue(postDao, check::check, onOpen = { settings.rescue.value.onOpen })
    }
    /** Traducción en el dispositivo (D-050): modelos de Mozilla en noBackupFilesDir, fuera de copias y del .fvault. */
    val translation by lazy {
        com.d4vram.feedvault.translate.Translation(
            com.d4vram.feedvault.translate.ModelStore(File(appContext.noBackupFilesDir, "translation"), Http.client(), "FeedVault/${BuildConfig.VERSION_NAME} (Android)"), workManager,
        )
    }
    val recentSearches by lazy { RecentSearches(appContext.getSharedPreferences("search", Context.MODE_PRIVATE)) }
}
