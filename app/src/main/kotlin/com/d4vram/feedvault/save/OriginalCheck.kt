package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.extract.Http.cappedString
import com.d4vram.feedvault.extract.XGuestApi
import com.d4vram.feedvault.model.Network
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/** Respuesta de la red sobre el original de un post guardado. Solo [GONE] pone el sello de Rescatado. */
enum class Verdict { ALIVE, GONE, UNKNOWN }

/**
 * ¿Sigue disponible el original? Rescatado (D-074). Regla de oro: [Verdict.GONE] solo con una señal explícita de la
 * propia red; un error de red, un 429, un 403, un 5xx o una redirección a un login son [Verdict.UNKNOWN], que nunca
 * cambia nada. Un falso «Rescatado» es peor que no decir nada. Las redes y cómo se pregunta a cada una viven aquí.
 */
class OriginalCheck(
    client: OkHttpClient,
    private val xBase: String = XGuestApi.BASE,
    private val bskyBase: String = "https://public.api.bsky.app",
    private val youtubeBase: String = "https://www.youtube.com",
) {
    // Las redirecciones se siguen a mano: a otro sitio (un login) no valen como respuesta.
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun check(post: Post): Verdict = withContext(Dispatchers.IO) {
        try {
            when (post.network) {
                Network.X -> x(post.canonicalUrl)
                Network.BLUESKY -> bluesky(post.canonicalUrl)
                Network.MASTODON -> mastodon(post.canonicalUrl)
                Network.YOUTUBE -> youtube(post.canonicalUrl)
                Network.WEB -> web(post.canonicalUrl)
                else -> Verdict.UNKNOWN // sin señal fiable sin sesión: ni se pregunta
            }
        } catch (_: IOException) {
            Verdict.UNKNOWN
        } catch (_: org.json.JSONException) {
            Verdict.UNKNOWN
        }
    }

    /**
     * La misma API de invitado que el extractor. Ya no está: `tweetResult` vacío (borrado o inexistente),
     * `TweetTombstone` o cuenta suspendida. Cuenta protegida, otro motivo, error o sin token = no se sabe.
     */
    private fun x(url: String): Verdict {
        val id = Regex("""/status/(\d+)""").find(url)?.groupValues?.get(1) ?: return Verdict.UNKNOWN
        val guest = client.newCall(XGuestApi.activate(xBase)).execute().use { r ->
            if (r.isSuccessful) JSONObject(r.body.cappedString()).optString("guest_token").ifBlank { null } else null
        } ?: return Verdict.UNKNOWN
        return client.newCall(XGuestApi.tweet(xBase, id, guest)).execute().use { r ->
            if (!r.isSuccessful) return Verdict.UNKNOWN
            val tweetResult = JSONObject(r.body.cappedString()).optJSONObject("data")?.optJSONObject("tweetResult") ?: return Verdict.UNKNOWN
            val result = tweetResult.optJSONObject("result") ?: return if (tweetResult.length() == 0) Verdict.GONE else Verdict.UNKNOWN
            when (result.optString("__typename")) {
                "Tweet", "TweetWithVisibilityResults" -> Verdict.ALIVE
                "TweetTombstone" -> Verdict.GONE
                "TweetUnavailable" -> if (result.optString("reason") == "Suspended") Verdict.GONE else Verdict.UNKNOWN
                else -> Verdict.UNKNOWN
            }
        }
    }

    /**
     * `NotFound` también sale si el autor cambió de nombre (el viejo ya no resuelve): solo cuenta como borrado si el
     * nombre sigue llevando a una cuenta.
     */
    private fun bluesky(url: String): Verdict {
        val s = url.toHttpUrlOrNull()?.pathSegments ?: return Verdict.UNKNOWN
        if (s.size < 4 || s[0] != "profile" || s[2] != "post") return Verdict.UNKNOWN
        val (actor, rkey) = s[1] to s[3]
        val thread = "$bskyBase/xrpc/app.bsky.feed.getPostThread".toHttpUrl().newBuilder()
            .addQueryParameter("uri", "at://$actor/app.bsky.feed.post/$rkey")
            .addQueryParameter("depth", "0").addQueryParameter("parentHeight", "0").build().toString()
        val verdict = get(thread) { r ->
            val body = r.body.cappedString()
            when {
                r.isSuccessful -> when {
                    JSONObject(body).optJSONObject("thread")?.has("post") == true -> Verdict.ALIVE
                    JSONObject(body).optJSONObject("thread")?.optBoolean("notFound") == true -> Verdict.GONE
                    else -> Verdict.UNKNOWN // bloqueado, u otra forma
                }
                r.code == 400 && JSONObject(body).optString("error") == "NotFound" -> Verdict.GONE
                else -> Verdict.UNKNOWN
            }
        }
        if (verdict != Verdict.GONE || actor.startsWith("did:")) return verdict
        val resolve = "$bskyBase/xrpc/com.atproto.identity.resolveHandle".toHttpUrl().newBuilder()
            .addQueryParameter("handle", actor).build().toString()
        return get(resolve) { r -> if (r.isSuccessful && JSONObject(r.body.cappedString()).optString("did").startsWith("did:")) Verdict.GONE else Verdict.UNKNOWN }
    }

    /** `https://instancia/@usuario/<id>` → la API de esa instancia. */
    private fun mastodon(url: String): Verdict {
        val u = url.toHttpUrlOrNull() ?: return Verdict.UNKNOWN
        val id = u.pathSegments.lastOrNull { it.isNotEmpty() }?.takeIf { it.all(Char::isDigit) } ?: return Verdict.UNKNOWN
        val api = u.newBuilder().encodedPath("/api/v1/statuses/$id").query(null).build().toString()
        return get(api) { r -> statusVerdict(r.code, gone = setOf(404)) }
    }

    /** oEmbed solo da 404 si el vídeo ya no existe; 401/403 = privado o sin incrustar, 400 = id raro: no se sabe. */
    private fun youtube(url: String): Verdict {
        val oembed = "$youtubeBase/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("url", url).addQueryParameter("format", "json").build().toString()
        return get(oembed) { r -> statusVerdict(r.code, gone = setOf(404)) }
    }

    /** La propia web: 404/410 = ya no está. Las redirecciones dentro de la misma web se siguen (hasta 3). */
    private fun web(url: String): Verdict {
        var current = url.toHttpUrlOrNull() ?: return Verdict.UNKNOWN
        repeat(4) {
            val next = client.newCall(Request.Builder().url(current).build()).execute().use { r ->
                if (!r.isRedirect) return statusVerdict(r.code, gone = setOf(404, 410))
                r.header("Location")?.let { current.resolve(it) }
            } ?: return Verdict.UNKNOWN
            val sameOrigin = next.scheme == current.scheme && next.port == current.port
            val upgrade = !current.isHttps && current.port == 80 && next.isHttps && next.port == 443
            if (next.host != current.host || !(sameOrigin || upgrade)) return Verdict.UNKNOWN
            current = next
        }
        return Verdict.UNKNOWN
    }

    private fun statusVerdict(code: Int, gone: Set<Int>) = when {
        code in gone -> Verdict.GONE
        code in 200..299 -> Verdict.ALIVE
        else -> Verdict.UNKNOWN
    }

    private inline fun get(url: String, verdict: (Response) -> Verdict): Verdict =
        client.newCall(Request.Builder().url(url).build()).execute().use(verdict)

    companion object {
        /** Redes que se comprueban. El resto (Reddit, Instagram…) no da una señal fiable sin sesión. */
        val NETWORKS = listOf(Network.X, Network.BLUESKY, Network.MASTODON, Network.YOUTUBE, Network.WEB)
        fun supports(network: Network) = network in NETWORKS
    }
}
