package com.d4vram.feedvault.extract

import android.content.Context
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import com.d4vram.feedvault.save.MAX_MEDIA_MB
import com.d4vram.feedvault.save.ProgressTarget
import com.d4vram.feedvault.save.SaveProgress
import com.d4vram.feedvault.save.VideoPolicy
import com.d4vram.feedvault.save.UrlNormalizer
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * Vídeo con yt-dlp, solo en `fdroid` y solo para vídeo (D-021): TikTok, Reels de Instagram y Facebook, YouTube (Shorts y vídeos).
 * yt-dlp baja el archivo a `dir/<uuid>/` y el post lleva URLs `file:`; MediaDownloader lo mueve a su sitio.
 * Sin ffmpeg: si vídeo y audio vienen separados (YouTube), yt-dlp deja los dos y los une AndroidAudioMuxer.
 */
class YtDlpExtractor(
    private val context: Context,
    private val dir: File,
    private val tool: VideoTool? = null,
    /** Ajustes de vídeo: si no toca descargar, yt-dlp solo lee los datos y MediaDownloader decide (como en las demás redes). */
    private val videoPolicy: () -> VideoPolicy = { VideoPolicy.DOWNLOAD },
    /** Tope de altura elegido en Ajustes → Compresión (720 por defecto, D-028). */
    private val maxHeight: () -> Int = { 720 },
) : Extractor {
    override val network = Network.TIKTOK // ponytail: la red real sale de la URL en parseYtDlpInfo

    override fun canHandle(url: String) = handles(url)

    override suspend fun extract(url: String): ExtractedPost = try {
        try {
            download(url)
        } catch (e: YoutubeDLException) {
            // Instagram y TikTok cambian a menudo y un yt-dlp viejo deja de servir (el de la librería, o uno
            // sin actualizar porque la revisión diaria espera al wifi). Si hay versión nueva verificada, se reintenta una vez.
            if (tool?.autoUpdate == true && tool.updateNow() is UpdateOutcome.Updated) download(url) else throw e
        }
    } catch (e: YoutubeDLException) {
        throw IOException(shortError(e.message))
    }

    private suspend fun download(url: String): ExtractedPost {
        val target = currentCoroutineContext()[ProgressTarget]
        return runInterruptible(Dispatchers.IO) { download(url, target) }
    }

    private fun download(url: String, target: ProgressTarget?): ExtractedPost {
        val ytdl = YoutubeDL.getInstance()
        ytdl.init(context) // la primera vez descomprime Python (segundos); luego no hace nada
        cleanOld()
        val out = File(dir, UUID.randomUUID().toString()).apply { mkdirs() }
        // Vídeos apagados o «Solo con wifi» con datos: no se baja nada (antes se bajaba y se tiraba: datos gastados).
        val fetch = videoPolicy() == VideoPolicy.DOWNLOAD
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("-f", FORMAT)
            // h264 primero: MediaMuxer y cualquier móvil lo reproducen; AV1 y VP9 no siempre.
            // Tope de altura (Ajustes, 720 por defecto, D-028) y 30 fps: YouTube da 720p60 y pesa casi el doble sin verse mejor en un móvil.
            addOption("-S", sortOption(maxHeight()))
            addOption("--max-filesize", "${MAX_MEDIA_MB}M") // mismo tope que MediaDownloader
            addOption("-o", File(out, "%(id)s.%(ext)s").path)
            addOption("--dump-json")
            addOption(if (fetch) "--no-simulate" else "--skip-download") // --dump-json solo simula; --no-simulate además baja
            // --dump-json calla todo; --no-quiet devuelve el «[download]  12.3% … ETA» a stdout, que la librería lee
            // para el callback (el JSON sigue saliendo en su propia línea). --newline: una línea por avance.
            addOption("--no-quiet")
            addOption("--newline")
        }
        val id = out.name
        try {
            val response = ytdl.execute(request, id) { percent, _, _ -> target?.let { SaveProgress.set(it.postId, percent / 100f) } }
            return parseYtDlpInfo(response.out.lineSequence().last { it.startsWith("{") }, url, out.listFiles().orEmpty().toList(), downloaded = fetch)
        } finally {
            ytdl.destroyProcessById(id) // si WorkManager cancela, no queda Python bajando
        }
    }

    /** Lo que MediaDownloader no se llevó (vídeo de más de MAX_MEDIA_MB, trabajo cancelado) se borra pasada una hora. */
    private fun cleanOld() {
        val limit = System.currentTimeMillis() - 60 * 60 * 1000
        dir.listFiles().orEmpty().filter { it.lastModified() < limit }.forEach { it.deleteRecursively() }
    }

    companion object {
        fun sortOption(maxHeight: Int) = "res:$maxHeight,fps:30,vcodec:h264"

        /**
         * Un solo archivo http (no HLS: sin ffmpeg quedaría en .ts) o vídeo + audio m4a para unirlos aquí.
         * Vídeo aparte solo si es H.264: MediaMuxer no mete VP9 en MP4 y el vídeo quedaba mudo (reels de Instagram,
         * que traen DASH en VP9 y un archivo único H.264 con sonido). Si no hay otra cosa, VP9 mudo antes que nada.
         */
        const val FORMAT = "bv*[ext=mp4][vcodec~='^(avc|h264)'][protocol^=http]+ba[ext=m4a][protocol^=http]" +
            "/b[ext=mp4][protocol^=http]/bv*[ext=mp4][protocol^=http]+ba[ext=m4a][protocol^=http]/b[ext=mp4]"

        /**
         * Enlaces que suelen ser vídeo. Las fotos de TikTok (`/photo/`) siguen por el genérico: yt-dlp no baja imágenes.
         */
        fun handles(url: String): Boolean {
            val u = UrlNormalizer.canonicalize(url)?.toHttpUrlOrNull() ?: return false
            val s = u.pathSegments.filter { it.isNotEmpty() }
            return when (u.host) {
                "tiktok.com" -> "video" in s || "story" in s || s.firstOrNull() == "t"
                "vm.tiktok.com", "vt.tiktok.com", "fb.watch" -> true
                // instagram.com/reel/<code>, /reels/<code>, /<usuario>/reel/<code>, /p/<code> y /stories/<usuario>/<id>.
                // Si yt-dlp no puede (foto, o historia que pide sesión), responde el genérico: el post no se pierde.
                "instagram.com" -> s.size >= 2 && (s[0] in REEL || s.getOrNull(1) in REEL || s[0] == "p" || s[0] == "stories")
                // facebook.com/reel/<id>, /watch?v=<id>, /<página>/videos/<id> y todo /share/… (r, v, p o sin tipo):
                // la app comparte los vídeos también como /share/p/ y /share/<id>. Facebook responde 400 a quien no es
                // navegador, así que el genérico nunca puede; si es una foto, yt-dlp falla y queda el enlace (FALLIDO).
                "facebook.com" -> s.firstOrNull() in setOf("reel", "watch", "share") || "videos" in s
                // youtube.com/shorts/<id> y /watch?v=<id> (youtu.be ya llega como /watch)
                "youtube.com" -> s.firstOrNull() == "shorts" || (s.firstOrNull() == "watch" && u.queryParameter("v") != null)
                else -> false
            }
        }

        private val REEL = setOf("reel", "reels")
    }
}

/** De todo lo que escribe yt-dlp (avisos de versión, de ffmpeg…) solo interesa la línea ERROR para failureReason. */
internal fun shortError(message: String?): String =
    message.orEmpty().lines().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
        ?: message.orEmpty().lines().lastOrNull { it.isNotBlank() }?.trim() ?: "yt-dlp failed"


/**
 * El JSON de `--dump-json` y los archivos que dejó yt-dlp → post. Sin vídeo (pasó del tope) queda incompleto.
 * [downloaded] = false (no tocaba bajar): el vídeo va con su URL remota y MediaDownloader aplica los ajustes de vídeo.
 */
internal fun parseYtDlpInfo(json: String, url: String, files: List<File>, downloaded: Boolean = true): ExtractedPost {
    val info = JSONObject(json)
    fun str(key: String) = info.optString(key).trim().ifEmpty { null }.takeIf { !info.isNull(key) }
    val webpage = str("webpage_url")
    val network = Network.fromCanonicalUrl(UrlNormalizer.canonicalize(webpage ?: url) ?: url)
    val audio = files.firstOrNull { it.extension == "m4a" }
    val video = files.filter { it != audio && it.extension != "part" }.maxByOrNull { it.length() }
    return ExtractedPost(
        network = network,
        // En TikTok e Instagram el título es la descripción repetida o «Video by …»: solo YouTube tiene título propio.
        title = if (network == Network.YOUTUBE) str("title") else null,
        text = (str("description") ?: str("title").takeIf { network != Network.YOUTUBE })?.let(::tidyDescription),
        // Instagram al revés que TikTok: uploader es el nombre visible y channel el usuario.
        authorName = if (network == Network.INSTAGRAM) str("uploader") else str("channel") ?: str("uploader"),
        // El primero que parezca un @usuario: en TikTok e Instagram uploader_id es numérico.
        authorHandle = (if (network == Network.INSTAGRAM) listOfNotNull(str("channel")) else listOfNotNull(str("uploader_id"), str("uploader")))
            .map { it.removePrefix("@") }.firstOrNull { HANDLE.matches(it) && !it.all(Char::isDigit) }?.let { "@$it" },
        publishedAt = info.optLong("timestamp").takeIf { it > 0 }?.let { it * 1000 },
        media = listOfNotNull(
            if (downloaded) video?.let {
                ExtractedMedia(
                    MediaType.VIDEO, it.toURI().toString(),
                    width = info.optInt("width").takeIf { w -> w > 0 }, height = info.optInt("height").takeIf { h -> h > 0 },
                    audioUrls = listOfNotNull(audio?.toURI()?.toString()),
                )
            } else remoteVideo(info),
        ),
        resolvedUrl = webpage,
        complete = if (downloaded) video != null else true, // sin bajar por los ajustes no falta nada: lo decide MediaDownloader
    )
}

/** Sin descarga: la URL del formato elegido (`url`), o la del vídeo y la del audio si van separados (`requested_formats`). */
private fun remoteVideo(info: JSONObject): ExtractedMedia? {
    val size = { m: ExtractedMedia -> m.copy(width = info.optInt("width").takeIf { it > 0 }, height = info.optInt("height").takeIf { it > 0 }) }
    info.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { return size(ExtractedMedia(MediaType.VIDEO, it)) }
    val formats = info.optJSONArray("requested_formats") ?: return null
    val parts = (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
    val video = parts.firstOrNull { it.optString("vcodec") != "none" }?.optString("url")?.takeIf { it.startsWith("http") } ?: return null
    val audio = parts.firstOrNull { it.optString("vcodec") == "none" }?.optString("url")?.takeIf { it.startsWith("http") }
    return size(ExtractedMedia(MediaType.VIDEO, video, audioUrls = listOfNotNull(audio)))
}

private val HANDLE = Regex("""[A-Za-z0-9._]+""")

/**
 * Párrafos donde quien escribió los quería. TikTok no guarda saltos de línea y se imitan con espacios:
 * 3 o más espacios = párrafo nuevo; cada 1️⃣…9️⃣ a media línea, también (como lo enseña TikTok); los hashtags del final, aparte.
 * Los saltos de línea reales (Instagram, YouTube) y los espacios sueltos se quedan como están.
 */
internal fun tidyDescription(text: String): String {
    var t = text.replace(SPACE_RUN, "\n\n").replace(KEYCAP_ITEM, "\n\n").trim()
    TRAILING_TAGS.find(t)?.takeIf { it.range.first > 0 }?.let { t = t.substring(0, it.range.first).trimEnd() + "\n\n" + it.value.trim() }
    return t
}

private val SPACE_RUN = Regex(""" {3,}""")
// Espacios antes de un emoji numerado: dígito (o # o *), selector de variante opcional y la tecla (U+20E3).
// Cadenas """crudas""": la barra invertida llega tal cual a la regex (en "…" normal, \s no compila).
private val KEYCAP_ITEM = Regex("""[ \t]+(?=[0-9#*]\uFE0F?\u20E3)""")
// Uno o más #etiqueta hasta el final, cada uno tras espacios (o al principio): «palabra#x» no cuenta.
private val TRAILING_TAGS = Regex("""(?:(?:^|[ \t]+)#[^\s#]+)+[ \t]*$""")
