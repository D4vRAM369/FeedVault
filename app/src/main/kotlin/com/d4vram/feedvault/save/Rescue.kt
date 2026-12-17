package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.SaveStatus

/**
 * Rescatado (D-074): pregunta por el original de un post guardado y apunta la respuesta. [check] es
 * [OriginalCheck.check] (una función para poder probarlo sin red). Solo una respuesta clara cambia algo:
 * GONE pone `goneAt` (la primera vez) y ALIVE lo quita; UNKNOWN no toca nada y se volverá a preguntar.
 */
class Rescue(
    private val dao: PostDao,
    private val check: suspend (Post) -> Verdict,
    private val onOpen: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Al abrir el post (lector o Marea), si el ajuste está encendido y toca. null = no tocaba preguntar. */
    suspend fun checkOnOpen(postId: Long): Verdict? {
        if (!onOpen()) return null
        val post = dao.getById(postId)?.takeIf(::due) ?: return null // getById ya deja fuera la papelera
        return check(post).also { apply(post, it) }
    }

    /** Guardado del todo o en parte, de una red que se comprueba, y sin respuesta clara en los últimos 7 días. */
    fun due(post: Post): Boolean =
        post.status in setOf(SaveStatus.OK, SaveStatus.PARTIAL) && OriginalCheck.supports(post.network) &&
            post.trashedAt == null && post.checkedAt.let { it == null || now() - it >= INTERVAL_MS }

    suspend fun apply(post: Post, verdict: Verdict) {
        when (verdict) {
            Verdict.GONE -> dao.setOriginalState(post.id, post.goneAt ?: now(), now())
            Verdict.ALIVE -> dao.setOriginalState(post.id, null, now())
            Verdict.UNKNOWN -> Unit
        }
    }

    /**
     * Repaso semanal (si el usuario lo activó): los posts que tocan, los más antiguos primero, una petición cada
     * [pauseMs] para no cargar a ninguna red, como mucho [limit]. Devuelve cuántos rescatados nuevos hay.
     */
    suspend fun weekly(pauseMs: Long = 2_000, limit: Int = 200): Int {
        var found = 0
        for (post in dao.dueForCheck(OriginalCheck.NETWORKS, now() - INTERVAL_MS, limit)) {
            val verdict = check(post)
            if (verdict == Verdict.GONE && post.goneAt == null) found++
            apply(post, verdict)
            kotlinx.coroutines.delay(pauseMs)
        }
        return found
    }

    companion object {
        const val INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}
