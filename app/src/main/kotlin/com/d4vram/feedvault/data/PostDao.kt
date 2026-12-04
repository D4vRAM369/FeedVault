package com.d4vram.feedvault.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class PostDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIgnoring(post: Post): Long

    /** Inserta el post; si su URL ya existe, devuelve el id del que ya estaba (sin tocarlo). */
    @Transaction
    open suspend fun insertOrGetId(post: Post): Long =
        insertIgnoring(post).takeIf { it != -1L } ?: findByUrl(post.canonicalUrl)!!.id

    @Query("SELECT * FROM Post WHERE id = :id")
    abstract suspend fun getById(id: Long): Post?

    @Query("SELECT * FROM Post WHERE canonicalUrl = :canonicalUrl")
    abstract suspend fun findByUrl(canonicalUrl: String): Post?

    @Update
    abstract suspend fun update(post: Post)

    /**
     * Escribe solo lo extraído, sin tocar lo que el usuario haya cambiado mientras tanto (categoría,
     * favorito, nota). COALESCE: un reintento que ya no encuentra texto no borra el que teníamos.
     */
    @Query(
        """UPDATE Post SET title = COALESCE(:title, title), text = COALESCE(:text, text),
           authorName = COALESCE(:authorName, authorName), authorHandle = COALESCE(:authorHandle, authorHandle),
           publishedAt = COALESCE(:publishedAt, publishedAt), status = :status, failureReason = NULL
           WHERE id = :id""",
    )
    abstract suspend fun applyExtraction(
        id: Long, title: String?, text: String?, authorName: String?, authorHandle: String?, publishedAt: Long?, status: SaveStatus,
    )

    @Query("UPDATE Post SET canonicalUrl = :canonicalUrl WHERE id = :id")
    abstract suspend fun setCanonicalUrl(id: Long, canonicalUrl: String)

    @Query("UPDATE Post SET status = :status, failureReason = :failureReason WHERE id = :id")
    abstract suspend fun setStatus(id: Long, status: SaveStatus, failureReason: String?)

    @Delete
    abstract suspend fun delete(post: Post)

    @Query("SELECT * FROM Post ORDER BY savedAt DESC")
    abstract fun observeAll(): Flow<List<Post>>

    @Transaction
    @Query("SELECT * FROM Post ORDER BY savedAt DESC")
    abstract fun observeAllWithMedia(): Flow<List<PostWithMedia>>

    @Query("SELECT Post.* FROM Post JOIN PostFts ON Post.id = PostFts.rowid WHERE PostFts MATCH :query ORDER BY Post.savedAt DESC")
    abstract suspend fun search(query: String): List<Post>

    @Query("SELECT * FROM Media WHERE postId = :postId ORDER BY position")
    abstract suspend fun mediaFor(postId: Long): List<Media>

    @Query("DELETE FROM Media WHERE postId = :postId")
    protected abstract suspend fun deleteMedia(postId: Long)

    @Insert
    protected abstract suspend fun insertMedia(media: List<Media>)

    @Transaction
    open suspend fun replaceMedia(postId: Long, media: List<Media>) {
        deleteMedia(postId)
        insertMedia(media)
    }
}
