package com.d4vram.feedvault.share

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.save.SharedFile
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Las URIs de vídeo o foto que trae un «Compartir» (SEND con EXTRA_STREAM o SEND_MULTIPLE). */
internal fun Intent.sharedStreams(): List<Uri> = when (action) {
    Intent.ACTION_SEND -> listOfNotNull(
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_STREAM),
    )
    Intent.ACTION_SEND_MULTIPLE -> (
        if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") getParcelableArrayListExtra(Intent.EXTRA_STREAM)
    ).orEmpty()
    else -> emptyList()
}

/**
 * Copia cada URI a `dir/<uuid>/<n>.<ext>`. Solo `content:`: un `file:` de otra app podría señalar a archivos
 * privados de FeedVault (la base de datos) y nos los llevaríamos como «vídeo». Lo que no es vídeo ni foto se salta.
 */
internal suspend fun copySharedFiles(resolver: ContentResolver, uris: List<Uri>, dir: File, fallbackType: String?): List<SharedFile> =
    withContext(Dispatchers.IO) {
        val out = File(dir, UUID.randomUUID().toString()).apply { mkdirs() }
        uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }.mapIndexedNotNull { i, uri ->
            val mime = resolver.getType(uri) ?: fallbackType?.takeUnless { it.endsWith("/*") } ?: return@mapIndexedNotNull null
            val type = mediaType(mime) ?: return@mapIndexedNotNull null
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
            val target = File(out, "$i.$ext")
            runCatching { resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } }
            if (target.length() > 0) SharedFile(target, type) else null.also { target.delete() }
        }
    }

internal fun mediaType(mime: String): MediaType? = when {
    mime == "image/gif" -> MediaType.GIF
    mime.startsWith("image/") -> MediaType.IMAGE
    mime.startsWith("video/") -> MediaType.VIDEO
    else -> null
}
