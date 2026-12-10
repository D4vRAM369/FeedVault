package com.d4vram.feedvault.save

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Progreso de la descarga de medios (0..1) por post, mientras se guarda. Lo escriben yt-dlp y MediaDownloader;
 * lo lee el lector para la barra de «Todavía guardando».
 * ponytail: en memoria del proceso (ExtractWorker corre en el mismo); si se cierra la app, la barra vuelve a salir al reabrir.
 */
object SaveProgress {
    private val state = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val byPost: StateFlow<Map<Long, Float>> = state

    /** Nunca hacia atrás (YouTube baja vídeo y luego audio: el segundo empezaría en 0) y de 1 % en 1 %, para no repintar por cada bloque. */
    fun set(postId: Long, value: Float) = state.update { m ->
        val old = m[postId] ?: -1f
        if (value >= 1f && old < 1f || value - old >= 0.01f) m + (postId to value.coerceIn(0f, 1f)) else m
    }

    fun clear(postId: Long) = state.update { it - postId }
}

/** Post que se guarda en esta corrutina: los extractores solo conocen la URL, así que el id viaja en el contexto. */
class ProgressTarget(val postId: Long) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ProgressTarget>
}
