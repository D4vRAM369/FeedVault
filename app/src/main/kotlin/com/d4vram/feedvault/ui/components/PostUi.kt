package com.d4vram.feedvault.ui.components

import com.d4vram.feedvault.model.Markdown
import androidx.compose.runtime.Immutable
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.Media
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.ui.theme.CategoryHue

/** Un post listo para pintar: con sus medios ordenados y su categoría resuelta. */
@Immutable
data class PostUi(
    val post: Post,
    val media: List<Media>,
    val category: Category?,
) {
    val id: Long get() = post.id

    /** null = «Sin categoría». */
    val hue: CategoryHue? = category?.let { CategoryHue.fromArgb(it.colorArgb) }

    /** El medio que hace de portada (el primero del carrusel). */
    val cover: Media? = media.firstOrNull()

    val imageCount: Int = media.count { it.type != MediaType.VIDEO }

    /** Medios que no llegaron a guardarse en el móvil (estado PARTIAL o vídeo que el flavor no descarga). */
    val missingMedia: Int = media.count { it.localPath == null }

    /** No es copia offline completa: PARCIAL o FALLIDO (filtro «Incompletos» de la biblioteca). */
    val incomplete: Boolean = post.status == SaveStatus.PARTIAL || post.status == SaveStatus.FAILED

    /** Texto principal sin marcas de Markdown (D-041); si la extracción aún no dio nada, el título o la propia URL. */
    val excerpt: String = post.text?.takeIf { it.isNotBlank() }?.let(Markdown::plain) ?: post.title?.takeIf { it.isNotBlank() } ?: post.canonicalUrl

    /** Autor visible; si no se conoce, el dominio de la URL. */
    val author: String = post.authorName?.takeIf { it.isNotBlank() }
        ?: post.authorHandle?.takeIf { it.isNotBlank() }
        ?: post.canonicalUrl.substringAfter("://").substringBefore('/')

    /** Comunidad donde se publicó (Reddit: «r/askspain»). Sale de la URL guardada: no hace falta columna nueva. */
    val community: String? = if (post.network == com.d4vram.feedvault.model.Network.REDDIT) subreddit(post.canonicalUrl) else null

    /**
     * Dónde y cómo se publicó, una línea por dato bajo el autor («r/askspain», «Memes/Humor»). Una línea cada uno porque
     * en la rejilla un texto largo se corta con «…» y se llevaba por delante lo que viniera detrás.
     */
    val context: List<String> = listOfNotNull(community, post.flair?.takeIf { it.isNotBlank() })

    companion object {
        private val SUBREDDIT = Regex("""^https?://(?:[a-z0-9-]+\.)?reddit\.com/r/([A-Za-z0-9_]+)(?:[/?#]|$)""", RegexOption.IGNORE_CASE)

        /** `https://reddit.com/r/askspain/comments/abc123` → `r/askspain`; un enlace sin `/r/` (redd.it, perfil) → null. */
        internal fun subreddit(url: String): String? = SUBREDDIT.find(url)?.groupValues?.get(1)?.let { "r/$it" }

        fun from(item: PostWithMedia, categories: Map<Long, Category>) = PostUi(
            post = item.post,
            media = item.media.sortedBy { it.position },
            category = item.post.categoryId?.let(categories::get),
        )
    }
}
