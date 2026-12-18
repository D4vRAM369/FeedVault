package com.d4vram.feedvault.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.flow.Flow

@Dao
abstract class PostDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIgnoring(post: Post): Long

    /** Inserta el post; si su URL ya existe, devuelve el id del que ya estaba (sin tocarlo). */
    @Transaction
    open suspend fun insertOrGetId(post: Post): Long =
        insertIgnoring(post).takeIf { it != -1L } ?: findByUrl(post.canonicalUrl)!!.id

    @Query("SELECT * FROM Post WHERE id = :id AND trashedAt IS NULL")
    abstract suspend fun getById(id: Long): Post?

    @Query("SELECT * FROM Post WHERE id = :id")
    abstract suspend fun getIncludingTrash(id: Long): Post?

    @Transaction
    @Query("SELECT * FROM Post WHERE trashedAt IS NOT NULL ORDER BY trashedAt DESC, id DESC")
    abstract fun observeTrash(): Flow<List<PostWithMedia>>

    // Un worker en cola ignorará el post en papelera. Al recuperarlo debe poder reintentarse.
    @Query(
        """UPDATE Post SET trashedAt = :at,
           failureReason = CASE WHEN status = 'PENDING' THEN 'feedvault:paused' ELSE failureReason END,
           status = CASE WHEN status = 'PENDING' THEN 'FAILED' ELSE status END
           WHERE id = :id AND trashedAt IS NULL""",
    )
    abstract suspend fun trash(id: Long, at: Long)

    @Query("UPDATE Post SET trashedAt = NULL WHERE id = :id AND trashedAt IS NOT NULL")
    abstract suspend fun restore(id: Long)

    @Query("DELETE FROM Post WHERE id = :id AND trashedAt IS NOT NULL")
    abstract suspend fun purge(id: Long): Int

    // La URL sigue siendo única en la papelera. Al compartirla otra vez se restaura la misma fila.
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
           publishedAt = COALESCE(:publishedAt, publishedAt), flair = COALESCE(:flair, flair), status = :status, failureReason = NULL
           WHERE id = :id""",
    )
    abstract suspend fun applyExtraction(
        id: Long, title: String?, text: String?, authorName: String?, authorHandle: String?, publishedAt: Long?, status: SaveStatus,
        flair: String? = null,
    )

    /** Un enlace que solo redirige (threads.com/share/…) se cambia por la URL del post: título de relleno fuera. */
    @Query("UPDATE Post SET canonicalUrl = :url, originalUrl = :url, title = NULL WHERE id = :id")
    abstract suspend fun adoptPostUrl(id: Long, url: String)

    @Query("UPDATE Post SET text = NULL WHERE id = :id")
    abstract suspend fun clearText(id: Long)

    @Query("UPDATE Post SET canonicalUrl = :canonicalUrl WHERE id = :id")
    abstract suspend fun setCanonicalUrl(id: Long, canonicalUrl: String)

    /** Mastodon no tiene host fijo: la red se sabe cuando responde su extractor. */
    @Query("UPDATE Post SET network = :network WHERE id = :id")
    abstract suspend fun setNetwork(id: Long, network: Network)

    @Query("UPDATE Post SET status = :status, failureReason = :failureReason WHERE id = :id")
    abstract suspend fun setStatus(id: Long, status: SaveStatus, failureReason: String?)

    /** Un intento más sin salida suma; cualquier otro resultado (bien, o un fallo que puede cambiar) pone la cuenta a 0. */
    @Query("UPDATE Post SET deadFails = CASE WHEN :dead THEN deadFails + 1 ELSE 0 END WHERE id = :id")
    abstract suspend fun countAttempt(id: Long, dead: Boolean)

    /** El lector y el repaso semanal compiten por una única consulta por post y semana. */
    @Query(
        """UPDATE Post SET checkedAt = :at WHERE id = :id AND trashedAt IS NULL AND status IN ('OK', 'PARTIAL')
           AND (checkedAt IS NULL OR checkedAt <= :before)""",
    )
    abstract suspend fun reserveOriginalCheck(id: Long, at: Long, before: Long): Int

    /** Rescatado: resultado de comprobar el original ([goneAt] null = sigue disponible). */
    @Query("UPDATE Post SET goneAt = :goneAt, checkedAt = :checkedAt WHERE id = :id")
    abstract suspend fun setOriginalState(id: Long, goneAt: Long?, checkedAt: Long)

    /** Posts guardados de [networks] sin comprobar desde [before], los más antiguos primero (repaso semanal). */
    @Query(
        """SELECT * FROM Post WHERE trashedAt IS NULL AND status IN ('OK', 'PARTIAL') AND network IN (:networks)
           AND (checkedAt IS NULL OR checkedAt <= :before) ORDER BY COALESCE(checkedAt, 0), savedAt LIMIT :limit""",
    )
    abstract suspend fun dueForCheck(networks: List<Network>, before: Long, limit: Int): List<Post>

    @Query("UPDATE Post SET failureReason = :failureReason WHERE id = :id")
    abstract suspend fun setFailureReason(id: Long, failureReason: String?)

    /** Quita títulos y textos de páginas de reto o error (Cloudflare «Just a moment…») guardados por versiones anteriores. */
    @Query(
        """UPDATE Post SET title = NULL WHERE lower(trim(title)) IN
           ('just a moment...', 'just a moment…', 'just a moment', 'attention required! | cloudflare', 'access denied', '403 forbidden')""",
    )
    abstract suspend fun clearErrorTitles()

    @Query(
        """UPDATE Post SET text = NULL WHERE length(text) < 300 AND (text LIKE '%Enable JavaScript and cookies to continue%'
           OR text LIKE '%Verifying you are human%' OR text LIKE '%Checking your browser%')""",
    )
    abstract suspend fun clearErrorTexts()

    @Query("SELECT id FROM Post WHERE trashedAt IS NULL AND status = 'PENDING' AND savedAt < :before")
    abstract suspend fun pendingIdsSavedBefore(before: Long): List<Long>

    @Delete
    abstract suspend fun delete(post: Post)

    @Query("SELECT * FROM Post WHERE trashedAt IS NULL ORDER BY savedAt DESC")
    abstract fun observeAll(): Flow<List<Post>>

    @Transaction
    @Query("SELECT * FROM Post WHERE trashedAt IS NULL ORDER BY savedAt DESC")
    abstract fun observeAllWithMedia(): Flow<List<PostWithMedia>>

    @Query("SELECT Post.* FROM Post JOIN PostFts ON Post.id = PostFts.rowid WHERE Post.trashedAt IS NULL AND PostFts MATCH :query ORDER BY Post.savedAt DESC")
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
    @Query("SELECT * FROM Post WHERE trashedAt IS NULL AND archived = 0 ORDER BY savedAt DESC")
    abstract fun observeLibrary(): Flow<List<PostWithMedia>>

    @Transaction
    @Query("SELECT * FROM Post WHERE id = :id AND trashedAt IS NULL")
    abstract fun observeWithMedia(id: Long): Flow<PostWithMedia?>

    /**
     * Búsqueda de texto completo con medios. Incluye lo archivado (RF-14).
     * @param ftsQuery consulta ya saneada por `SearchQuery.toFts`, nunca el texto del usuario tal cual.
     */
    @Transaction
    @Query(
        """SELECT Post.* FROM Post JOIN PostFts ON Post.id = PostFts.rowid
           WHERE Post.trashedAt IS NULL AND PostFts MATCH :ftsQuery ORDER BY Post.savedAt DESC""",
    )
    abstract fun observeSearch(ftsQuery: String): Flow<List<PostWithMedia>>

    @Query("SELECT COUNT(*) FROM Post WHERE trashedAt IS NULL")
    abstract fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM Post WHERE trashedAt IS NULL AND archived = 1")
    abstract fun observeArchivedCount(): Flow<Int>

    @Query("UPDATE Post SET favorite = :favorite WHERE id = :id")
    abstract suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE Post SET text = :text WHERE id = :id")
    abstract suspend fun setText(id: Long, text: String?)

    @Query("UPDATE Post SET note = :note WHERE id = :id")
    abstract suspend fun setNote(id: Long, note: String?)

    /** Cada apertura en el lector: alimenta el peso de Marea (lo nunca reabierto vuelve antes). Verlo cumple el «más tarde». */
    @Query("UPDATE Post SET openCount = openCount + 1, lastSeenAt = :at, snoozedUntil = NULL WHERE id = :id")
    abstract suspend fun markOpened(id: Long, at: Long)

    @Query("SELECT * FROM Category ORDER BY position, name")
    abstract fun observeCategories(): Flow<List<Category>>

    @Query("SELECT * FROM Tag ORDER BY name")
    abstract fun observeTags(): Flow<List<Tag>>

    @Query("SELECT PostTagCrossRef.* FROM PostTagCrossRef JOIN Post ON Post.id = postId WHERE Post.trashedAt IS NULL")
    abstract fun observeTagLinks(): Flow<List<PostTagCrossRef>>

    @Query("SELECT Tag.* FROM Tag JOIN PostTagCrossRef ON Tag.id = PostTagCrossRef.tagId WHERE PostTagCrossRef.postId = :postId ORDER BY Tag.name")
    abstract fun observeTagsFor(postId: Long): Flow<List<Tag>>

    @Query("SELECT * FROM Category WHERE id = :id")
    abstract fun observeCategory(id: Long): Flow<Category?>

    // ── Organizar (categorías, etiquetas, archivo) y Marea. Solo consultas: el esquema v1 no cambia. ──

    @Query("UPDATE Post SET archived = :archived WHERE id = :id")
    abstract suspend fun setArchived(id: Long, archived: Boolean)

    /** «Vuelven pronto» (H): lo aplazado que aún no ha vuelto, el más cercano primero. */
    @Query("SELECT * FROM Post WHERE trashedAt IS NULL AND archived = 0 AND snoozedUntil > :after ORDER BY snoozedUntil")
    abstract fun observeSnoozed(after: Long): Flow<List<Post>>

    /** «Otra vez más tarde» en Marea (M2); null lo devuelve (Deshacer). */
    @Query("UPDATE Post SET snoozedUntil = :until WHERE id = :id")
    abstract suspend fun setSnoozedUntil(id: Long, until: Long?)

    @Query("UPDATE Post SET categoryId = :categoryId WHERE id = :id")
    abstract suspend fun setCategory(id: Long, categoryId: Long?)

    @Query("SELECT id FROM Post WHERE trashedAt IS NULL AND categoryId = :categoryId")
    abstract suspend fun postIdsIn(categoryId: Long): List<Long>

    @Query("DELETE FROM PostTagCrossRef WHERE postId = :postId")
    abstract suspend fun clearTags(postId: Long)

    /** Posts sin categoría (para borrarlos todos desde Categorías). */
    @Query("SELECT id FROM Post WHERE trashedAt IS NULL AND categoryId IS NULL")
    abstract suspend fun uncategorizedIds(): List<Long>

    @Query("SELECT categoryId, COUNT(*) AS n FROM Post WHERE trashedAt IS NULL GROUP BY categoryId")
    abstract fun observeCategoryCounts(): Flow<List<CategoryCount>>

    @Query("SELECT tagId, COUNT(*) AS n FROM PostTagCrossRef JOIN Post ON Post.id = postId WHERE Post.trashedAt IS NULL GROUP BY tagId")
    abstract fun observeTagCounts(): Flow<List<TagCount>>

    @Insert
    abstract suspend fun insertCategory(category: Category): Long

    @Update
    abstract suspend fun updateCategories(categories: List<Category>)

    /** Sus posts pasan a «Sin categoría» solos: la clave foránea es ON DELETE SET NULL. */
    @Query("DELETE FROM Category WHERE id = :id")
    abstract suspend fun deleteCategory(id: Long)

    @Query("SELECT * FROM Category ORDER BY position, name")
    abstract suspend fun categories(): List<Category>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertTagIgnoring(tag: Tag): Long

    /** Sin distinguir mayúsculas (la columna es NOCASE). */
    @Query("SELECT * FROM Tag WHERE name = :name")
    abstract suspend fun findTag(name: String): Tag?

    /** Crea la etiqueta o devuelve la que ya se llama así. */
    @Transaction
    open suspend fun tagId(name: String): Long = insertTagIgnoring(Tag(name = name)).takeIf { it != -1L } ?: findTag(name)!!.id

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addTag(link: PostTagCrossRef)

    @Query("DELETE FROM PostTagCrossRef WHERE postId = :postId AND tagId = :tagId")
    abstract suspend fun removeTag(postId: Long, tagId: Long)

    @Query("UPDATE Tag SET name = :name WHERE id = :id")
    abstract suspend fun renameTag(id: Long, name: String)

    @Query("INSERT OR IGNORE INTO PostTagCrossRef (postId, tagId) SELECT postId, :into FROM PostTagCrossRef WHERE tagId = :from")
    protected abstract suspend fun copyTagLinks(from: Long, into: Long)

    /** Borra la etiqueta; sus enlaces con posts caen en cascada (los posts no se tocan). */
    @Query("DELETE FROM Tag WHERE id = :id")
    abstract suspend fun deleteTag(id: Long)

    /** Fusiona [from] en [into]: sus posts pasan a la otra etiqueta (sin duplicar) y [from] desaparece. */
    @Transaction
    open suspend fun mergeTags(from: Long, into: Long) {
        if (from == into) return
        copyTagLinks(from, into)
        deleteTag(from) // sus enlaces caen en cascada
    }

    /** Lo exportable: todo menos los posts de archivo ([Network.LOCAL]), que no tienen URL de la que recuperar nada. */
    @Query("SELECT * FROM Post WHERE trashedAt IS NULL AND network != 'LOCAL' ORDER BY savedAt")
    abstract suspend fun postsForExport(): List<Post>

    @Query("SELECT PostTagCrossRef.postId AS postId, Tag.name AS name FROM PostTagCrossRef JOIN Tag ON Tag.id = PostTagCrossRef.tagId JOIN Post ON Post.id = PostTagCrossRef.postId WHERE Post.trashedAt IS NULL ORDER BY Tag.name")
    abstract suspend fun tagNames(): List<PostTagName>

    @Query("UPDATE Media SET localPath = NULL WHERE id = :id AND postId = :postId AND localPath = :path AND sourceUrl = :source AND (SELECT COUNT(*) FROM Media WHERE localPath = :path) = 1")
    abstract suspend fun detachCopy(id: Long, postId: Long, path: String, source: String): Int

    @Query("UPDATE Post SET status = 'PARTIAL' WHERE id = :id AND status = 'OK'")
    abstract suspend fun markMissingCopy(id: Long)

    @Query("SELECT type, localPath FROM Media WHERE localPath IS NOT NULL")
    abstract suspend fun storedMedia(): List<StoredMedia>
}

data class CategoryCount(val categoryId: Long?, val n: Int)
data class TagCount(val tagId: Long, val n: Int)
data class PostTagName(val postId: Long, val name: String)
data class StoredMedia(val type: MediaType, val localPath: String)
