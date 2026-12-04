package com.d4vram.feedvault.save

import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.extract.ExtractedMedia
import com.d4vram.feedvault.extract.ExtractedPost
import com.d4vram.feedvault.extract.ExtractionException
import com.d4vram.feedvault.extract.Extractor
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network

/** Extractor falso: devuelve un post fijo o lanza ExtractionException. */
class FakeExtractor(
    override val network: Network,
    private val fails: Boolean,
    private val media: List<ExtractedMedia> = emptyList(),
    private val text: String? = "Texto del post",
    private val onExtract: suspend (url: String) -> Unit = {},
    private val resolvedUrl: String? = null,
    private val complete: Boolean = true,
) : Extractor {
    override fun canHandle(url: String) = network == Network.WEB || url.contains(network.name.lowercase())
    override suspend fun extract(url: String): ExtractedPost {
        onExtract(url)
        if (fails) throw ExtractionException("$network no responde")
        return ExtractedPost(network, "Título", text, "Autora", "@autora", 1000L, media, resolvedUrl, complete)
    }
}

/** App de Robolectric con WorkManager de pruebas y el registry indicado. */
fun testApp(registry: ExtractorRegistry): FeedVaultApp {
    val app = ApplicationProvider.getApplicationContext<FeedVaultApp>()
    WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    app.container = AppContainer(app, registry)
    return app
}
