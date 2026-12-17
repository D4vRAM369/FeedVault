package com.d4vram.feedvault.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import com.d4vram.feedvault.model.Network

// Esquema v1 completo (SPEC §5.3) desde el primer día: una vez instalado en el móvil
// queda congelado, y todo cambio posterior necesita migración. Los enum se guardan por
// nombre (conversión integrada de Room), así reordenarlos no corrompe datos.

enum class SaveStatus { PENDING, OK, PARTIAL, FAILED }

enum class MediaType { IMAGE, VIDEO, GIF }

@Entity(
    indices = [Index(value = ["canonicalUrl"], unique = true), Index("categoryId")],
    foreignKeys = [ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL)],
)
data class Post(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val canonicalUrl: String,
    /** La URL tal como se compartió: la que se descarga y la que abre «Ver original». */
    val originalUrl: String,
    val network: Network,
    val title: String?,
    val text: String?,
    val authorName: String?,
    val authorHandle: String?,
    val authorAvatarPath: String?,
    val publishedAt: Long?,
    val savedAt: Long,
    val status: SaveStatus,
    val failureReason: String?,
    val categoryId: Long?,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val openCount: Int = 0,
    val lastSeenAt: Long? = null,
    val note: String? = null,
    /** Intentos seguidos que acabaron sin salida (borrado, privado, 4xx…). Con [com.d4vram.feedvault.save.BulkRegenerate.MAX_DEAD_FAILS] ni «todos» lo vuelve a pedir. */
    @androidx.room.ColumnInfo(defaultValue = "0") val deadFails: Int = 0,
    /** Etiqueta que la comunidad pone al post (flair de Reddit: «Pregunta», «Meme»…). Room v5. */
    val flair: String? = null,
    /** En la papelera se conservan la organización y las copias hasta que el usuario las retire. */
    val trashedAt: Long? = null,
    /** «Otra vez más tarde» en Marea (M2): no vuelve antes de este instante; al llegar, tiene prioridad. Room v7. */
    val snoozedUntil: Long? = null,
    /** Rescatado: cuándo dijo la red por primera vez que el original ya no está disponible. null = vivo o sin comprobar. Room v8. */
    val goneAt: Long? = null,
    /** Última comprobación del original con respuesta clara (sigue o ya no está). Sirve para no repetir antes de 7 días. Room v8. */
    val checkedAt: Long? = null,
)

@Entity(
    indices = [Index("postId")],
    foreignKeys = [ForeignKey(entity = Post::class, parentColumns = ["id"], childColumns = ["postId"], onDelete = ForeignKey.CASCADE)],
)
data class Media(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val postId: Long,
    val type: MediaType,
    val localPath: String?,
    val sourceUrl: String,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val position: Int,
)

@Entity
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val icon: String?,
    val position: Int,
)

@Entity(indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    // NOCASE: «Cocina» y «cocina» son la misma etiqueta (cambiarlo después exigiría reconstruir la tabla).
    @androidx.room.ColumnInfo(collate = androidx.room.ColumnInfo.NOCASE) val name: String,
)

@Entity(
    primaryKeys = ["postId", "tagId"],
    indices = [Index("tagId")],
    foreignKeys = [
        ForeignKey(entity = Post::class, parentColumns = ["id"], childColumns = ["postId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PostTagCrossRef(val postId: Long, val tagId: Long)

/**
 * Un subrayado del lector (Room v9). [quote] es el texto tal como se ve (sin Markdown): el lector lo vuelve a encontrar
 * en el post para pintarlo. [color] es el índice 0–3 de la barra de colores, sin nombre. [lastSeenAt] y [snoozedUntil]
 * son para la Marea de subrayados, con las mismas reglas que la de posts.
 */
@Entity(
    indices = [Index("postId")],
    foreignKeys = [ForeignKey(entity = Post::class, parentColumns = ["id"], childColumns = ["postId"], onDelete = ForeignKey.CASCADE)],
)
data class Highlight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val postId: Long,
    val quote: String,
    val color: Int,
    val note: String? = null,
    val createdAt: Long,
    val lastSeenAt: Long? = null,
    val snoozedUntil: Long? = null,
)

/** Subrayado con su post, para la pantalla «Subrayados» y la Marea de subrayados. */
data class HighlightWithPost(
    @androidx.room.Embedded val highlight: Highlight,
    @androidx.room.Relation(parentColumn = "postId", entityColumn = "id") val post: Post,
)

/** Índice de texto completo sobre Post. unicode61: ignora mayúsculas y tildes («canción» = «cancion»). */
@Fts4(contentEntity = Post::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity
data class PostFts(
    val title: String?,
    val text: String?,
    val authorName: String?,
    val authorHandle: String?,
    val note: String?,
)

/** Post con sus medios, para las listas. */
data class PostWithMedia(
    @androidx.room.Embedded val post: Post,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "postId") val media: List<Media>,
)
