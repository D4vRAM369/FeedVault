package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractionException
import com.d4vram.feedvault.extract.RedditPageParser

/**
 * Guarda lo que el usuario capturó en «Completar desde Reddit»: el HTML de la página ya pintada.
 * Mismo camino que una extracción normal: medios a `filesDir/media/<postId>/`, estado OK o PARTIAL.
 */
class RedditCapture(private val dao: PostDao, private val downloader: MediaDownloader) {
    suspend fun save(postId: Long, html: String): SaveStatus {
        val post = dao.getById(postId) ?: throw ExtractionException("Post deleted")
        val p = RedditPageParser.parse(html)
        val previous = dao.mediaFor(postId).mapNotNull { m -> m.localPath?.let { m.sourceUrl to it } }.toMap()
        val downloaded = downloader.download(postId, post.network, p.media, previous)
        dao.replaceMedia(postId, downloaded.media)
        val status = if (downloaded.failedCount > 0 || !p.complete) SaveStatus.PARTIAL else SaveStatus.OK
        dao.applyExtraction(postId, p.title, p.text, null, p.authorHandle, p.publishedAt, status)
        return status
    }
}
