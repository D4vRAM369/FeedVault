package com.d4vram.feedvault

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder

/** Punto de arranque de la app: crea el contenedor de dependencias. */
class FeedVaultApp : Application(), SingletonImageLoader.Factory {
    // var para que los tests puedan sustituirlo por uno con extractores falsos.
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Coil con decodificador de fotogramas: la portada de un vídeo guardado es su primer fotograma (en vez de gris). */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()
}
