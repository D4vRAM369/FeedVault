package com.d4vram.feedvault.extract

import android.content.SharedPreferences
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Token de la API oficial de Reddit para una «installed app», sin iniciar sesión (grant
 * `installed_client`): solo client_id, sin secreto. Se guarda hasta que caduca.
 * El device_id es aleatorio y se conserva: Reddit lo usa para contar peticiones por instalación.
 */
class RedditAuth(
    private val client: OkHttpClient,
    private val clientId: String,
    private val prefs: SharedPreferences,
    val userAgent: String,
    private val tokenUrl: String = "https://www.reddit.com/api/v1/access_token",
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Token válido (pide uno nuevo si no hay o ha caducado). Bloquea: llamar en Dispatchers.IO. */
    @Synchronized
    fun token(): String {
        val cached = prefs.getString(TOKEN, null)
        if (cached != null && now() < prefs.getLong(EXPIRES, 0)) return cached
        val body = FormBody.Builder()
            .add("grant_type", GRANT)
            .add("device_id", deviceId())
            .build()
        val request = Request.Builder().url(tokenUrl).post(body)
            .header("Authorization", Credentials.basic(clientId, ""))
            .header("User-Agent", userAgent)
            .build()
        val json = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ExtractionException("Reddit token HTTP ${response.code}")
            try { JSONObject(response.body.string()) } catch (e: JSONException) { throw ExtractionException("Reddit token not JSON") }
        }
        val token = json.optString("access_token").ifBlank { null } ?: throw ExtractionException("Reddit token: ${json.optString("error")}")
        // Un minuto de margen: que no caduque entre pedirlo y usarlo.
        val expiresAt = now() + (json.optLong("expires_in", 3600) - 60).coerceAtLeast(0) * 1000
        prefs.edit().putString(TOKEN, token).putLong(EXPIRES, expiresAt).apply()
        return token
    }

    /** Tras un 401: el siguiente [token] pide uno nuevo. */
    fun invalidate() = prefs.edit().remove(TOKEN).remove(EXPIRES).apply()

    private fun deviceId(): String = prefs.getString(DEVICE_ID, null) ?: buildString {
        // Reddit pide entre 20 y 30 caracteres ASCII.
        val random = SecureRandom()
        repeat(24) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }.also { prefs.edit().putString(DEVICE_ID, it).apply() }

    companion object {
        const val GRANT = "https://oauth.reddit.com/grants/installed_client"
        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        private const val TOKEN = "token"
        private const val EXPIRES = "expires_at"
        private const val DEVICE_ID = "device_id"

        /** Formato que piden las reglas de la API: `<plataforma>:<app id>:<versión> (by /u/<usuario>)`. */
        fun userAgent(version: String, username: String?): String =
            "android:io.github.d4vram369.feedvault:v$version" + (username?.takeIf { it.isNotBlank() }?.let { " (by /u/$it)" } ?: "")
    }
}
