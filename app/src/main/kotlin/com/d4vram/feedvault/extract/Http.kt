package com.d4vram.feedvault.extract

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.ResponseBody

object Http {
    /** Navegador móvil genérico: muchas redes sirven una página vacía a clientes desconocidos. */
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val MAX_HTML_BYTES = 2 * 1024 * 1024

    private val shared: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // Solo si la petición no trae el suyo: la API de Reddit exige un User-Agent que identifique la app.
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(if (request.header("User-Agent") != null) request else request.newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build() // sigue redirecciones por defecto
    }

    fun client(): OkHttpClient = shared

    /** Como mucho MAX_HTML_BYTES: una respuesta gigante no puede tumbar la app (si se corta, el JSON queda roto y falla). */
    fun ResponseBody.cappedString(): String {
        val source = source()
        source.request(MAX_HTML_BYTES.toLong())
        return source.buffer.readString(minOf(source.buffer.size, MAX_HTML_BYTES.toLong()), Charsets.UTF_8)
    }
}
