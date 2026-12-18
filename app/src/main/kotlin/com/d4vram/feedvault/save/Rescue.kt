package com.d4vram.feedvault.save

import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao

/**
 * Rescatado (D-074): pregunta por el original de un post guardado y apunta la respuesta. [check] es
 * [OriginalCheck.check] (una función para poder probarlo sin red). Solo una respuesta clara cambia algo:
 * GONE pone `goneAt` (la primera vez) y ALIVE lo quita; UNKNOWN conserva el sello y cuenta como intento.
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
        val post = dao.getById(postId) ?: return null // getById ya deja fuera la papelera
        if (!OriginalCheck.supports(post.network)) return null
        return checkIfDue(post)
    }

    private suspend fun checkIfDue(post: Post): Verdict? {
        val at = now()
        if (dao.reserveOriginalCheck(post.id, at, at - INTERVAL_MS) == 0) return null
        val verdict = check(post)
        when (verdict) {
            Verdict.GONE -> dao.setOriginalState(post.id, post.goneAt ?: at, at)
            Verdict.ALIVE -> dao.setOriginalState(post.id, null, at)
            Verdict.UNKNOWN -> Unit
        }
        return verdict
    }

    /**
     * Repaso semanal (si el usuario lo activó): los posts que tocan, los más antiguos primero, una petición cada
     * [pauseMs] para no cargar a ninguna red, como mucho [limit]. Devuelve cuántos rescatados nuevos hay.
     */
    suspend fun weekly(pauseMs: Long = 2_000, limit: Int = 200): Int {
        var found = 0
        for (post in dao.dueForCheck(OriginalCheck.NETWORKS, now() - INTERVAL_MS, limit)) {
            val verdict = checkIfDue(post) ?: continue
            if (verdict == Verdict.GONE && post.goneAt == null) found++
            kotlinx.coroutines.delay(pauseMs)
        }
        return found
    }

    companion object {
        const val INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}
