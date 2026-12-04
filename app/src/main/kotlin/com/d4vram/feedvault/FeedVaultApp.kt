package com.d4vram.feedvault

import android.app.Application

/** Punto de arranque de la app: crea el contenedor de dependencias. */
class FeedVaultApp : Application() {
    // var para que los tests puedan sustituirlo por uno con extractores falsos.
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
