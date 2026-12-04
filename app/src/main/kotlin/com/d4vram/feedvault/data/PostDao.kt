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

    // ── Biblioteca, lector y búsqueda (fase 4). Solo consultas: el esquema v1 no cambia. ──

    /** Biblioteca: lo archivado sale de Inicio (RF-14), lo más reciente primero. */
    @Transaction
    @Query("SELECT * FROM Post WHERE archived = 0 ORDER BY savedAt DESC")
    abstract fun observeLibrary(): Flow<List<PostWithMedia>>

    @Transaction
    @Query("SELECT * FROM Post WHERE id = :id")
    abstract fun observeWithMedia(id: Long): Flow<PostWithMedia?>

    /**
     * Búsqueda de texto completo con medios. Incluye lo archivado (RF-14).
     * @param ftsQuery consulta ya saneada por `SearchQuery.toFts`, nunca el texto del usuario tal cual.
     */
    @Transaction
    @Query(
        """SELECT Post.* FROM Post JOIN PostFts ON Post.id = PostFts.rowid
           WHERE PostFts MATCH :ftsQuery ORDER BY Post.savedAt DESC""",
    )
    abstract fun observeSearch(ftsQuery: String): Flow<List<PostWithMedia>>

    @Query("SELECT COUNT(*) FROM Post")
    abstract fun observeCount(): Flow<Int>

    @Query("UPDATE Post SET favorite = :favorite WHERE id = :id")
    abstract suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE Post SET note = :note WHERE id = :id")
    abstract suspend fun setNote(id: Long, note: String?)

    /** Cada apertura en el lector: alimenta el peso de Marea (lo nunca reabierto vuelve antes). */
    @Query("UPDATE Post SET openCount = openCount + 1, lastSeenAt = :at WHERE id = :id")
    abstract suspend fun markOpened(id: Long, at: Long)

    @Query("SELECT * FROM Category ORDER BY position, name")
    abstract fun observeCategories(): Flow<List<Category>>

    @Query("SELECT * FROM Tag ORDER BY name")
    abstract fun observeTags(): Flow<List<Tag>>

    @Query("SELECT * FROM PostTagCrossRef")
    abstract fun observeTagLinks(): Flow<List<PostTagCrossRef>>

    @Query("SELECT Tag.* FROM Tag JOIN PostTagCrossRef ON Tag.id = PostTagCrossRef.tagId WHERE PostTagCrossRef.postId = :postId ORDER BY Tag.name")
    abstract fun observeTagsFor(postId: Long): Flow<List<Tag>>

    @Query("SELECT * FROM Category WHERE id = :id")
    abstract fun observeCategory(id: Long): Flow<Category?>
}
