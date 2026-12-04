package com.d4vram.feedvault

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.d4vram.feedvault.data.FeedVaultDatabase
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.extract.RedditExtractor
import com.d4vram.feedvault.extract.XExtractor
import com.d4vram.feedvault.extract.GenericExtractor
import com.d4vram.feedvault.extract.Http
import com.d4vram.feedvault.save.MediaDownloader
import com.d4vram.feedvault.save.SaveRepository
import java.io.File

/**
 * Dependencias de la app, creadas a mano y sin librería de inyección.
 * Todo es `lazy`: nada se abre hasta que alguien lo usa (arranque rápido, tests que sustituyen piezas).
 */
class AppContainer(context: Context, registry: ExtractorRegistry? = null) {
    private val appContext = context.applicationContext

    val db: FeedVaultDatabase by lazy {
        Room.databaseBuilder(appContext, FeedVaultDatabase::class.java, "feedvault.db").build()
    }
    val postDao by lazy { db.postDao() }

    // Uno por red; si no hay ninguno para la URL o falla, responde el genérico.
    val registry: ExtractorRegistry by lazy {
        registry ?: Http.client().let { http ->
            ExtractorRegistry(listOf(XExtractor(http), RedditExtractor(http)), GenericExtractor(http))
        }
    }
    val mediaDownloader by lazy { MediaDownloader(Http.client(), File(appContext.filesDir, "media")) }
    val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }
    val saveRepository by lazy { SaveRepository(postDao, workManager) }
}
