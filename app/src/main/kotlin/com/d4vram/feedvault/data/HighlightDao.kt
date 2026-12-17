package com.d4vram.feedvault.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface HighlightDao {
    @Insert
    suspend fun insert(highlight: Highlight): Long

    /** Los de un post, en el orden en que se hicieron (la hoja del lector los ordena por su sitio en el texto). */
    @Query("SELECT * FROM Highlight WHERE postId = :postId ORDER BY id")
    fun observeFor(postId: Long): Flow<List<Highlight>>

    /** Todos, el más reciente primero; los de posts en la papelera no salen. */
    @Transaction
    @Query("SELECT Highlight.* FROM Highlight JOIN Post ON Post.id = Highlight.postId WHERE Post.trashedAt IS NULL ORDER BY Highlight.createdAt DESC, Highlight.id DESC")
    fun observeAll(): Flow<List<HighlightWithPost>>

    @Transaction
    @Query("SELECT Highlight.* FROM Highlight JOIN Post ON Post.id = Highlight.postId WHERE Post.trashedAt IS NULL")
    suspend fun all(): List<HighlightWithPost>

    /** Cuántos hay fuera de la papelera (el filtro de Biblioteca solo sale si hay alguno). */
    @Query("SELECT COUNT(*) FROM Highlight JOIN Post ON Post.id = Highlight.postId WHERE Post.trashedAt IS NULL")
    fun observeCount(): Flow<Int>

    @Query("UPDATE Highlight SET color = :color WHERE id = :id")
    suspend fun setColor(id: Long, color: Int)

    @Query("UPDATE Highlight SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    @Query("DELETE FROM Highlight WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE Highlight SET lastSeenAt = :at, snoozedUntil = NULL WHERE id IN (:ids)")
    suspend fun markSeen(ids: List<Long>, at: Long)

    @Query("UPDATE Highlight SET snoozedUntil = :until WHERE id = :id")
    suspend fun snooze(id: Long, until: Long?)
}
