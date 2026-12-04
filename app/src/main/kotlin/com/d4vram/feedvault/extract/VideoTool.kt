package com.d4vram.feedvault.extract

/** yt-dlp en `fdroid` (D-021); en `play` no existe. Lo que necesitan los Ajustes para mostrarlo y actualizarlo. */
interface VideoTool {
    /** Versión que se está usando, o null si aún no se pudo leer. */
    suspend fun version(): String?

    /** Baja la última versión, comprueba SHA-256 y firma GPG y solo entonces la cambia. */
    suspend fun updateNow(): UpdateOutcome

    /** Una vez al día, solo con Wi-Fi. */
    var autoUpdate: Boolean

    /** Programa la comprobación diaria si [autoUpdate] está activado (al abrir la app). */
    fun scheduleUpdates()
}

sealed interface UpdateOutcome {
    data class Updated(val version: String) : UpdateOutcome
    data class UpToDate(val version: String) : UpdateOutcome
    data class Failed(val reason: String) : UpdateOutcome
}
