package com.d4vram.feedvault.save

import androidx.room.withTransaction
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.FeedVaultDatabase
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.PostTagCrossRef
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.data.cleanTagName
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import com.d4vram.feedvault.ui.theme.CategoryHue
import java.util.Locale

/** Una categoría del archivo vista contra lo que ya hay: si existe (mismo nombre) y cuántos posts son nuevos. */
data class CategoryPreview(val name: String, val exists: Boolean, val newPosts: Int, val existing: Int)

/** Lo que pasaría al importar, antes de tocar nada. [discarded]: filas sin URL o con una URL que no vale. */
data class ImportPreview(
    val file: TransferFile,
    val perCategory: List<CategoryPreview>,
    val uncategorized: Int,
    val newPosts: Int,
    val existing: Int,
    val discarded: Int,
) {
    /** Posts con su URL ya canónica, sin repetidos. */
    internal var entries: List<Pair<String, TransferPost>> = emptyList()
}

/** Categoría que ya existe con ese nombre: meter ahí los posts, o crear «Nombre (2)». */
/**
 * Qué hacer con los posts del archivo que ya tienes (misma URL).
 * SKIP: los tuyos se quedan (solo suman etiquetas, y entran en la categoría si no tenían ninguna).
 * OVERWRITE: título, texto, autor, nota, favorito, etiquetas y categoría pasan a ser los del archivo; lo que el archivo
 * deja vacío se conserva y los medios no se tocan.
 * REPLACE: OVERWRITE y, además, los posts de tus categorías fusionadas que no vienen en el archivo salen de ellas
 * (pasan a «Sin categoría»; no se borra nada).
 */
enum class DuplicateMode { SKIP, OVERWRITE, REPLACE }

enum class CategoryConflict { MERGE, COPY }

/**
 * Exportar e importar posts y categorías en JSON/CSV ([TransferFormat]). Importar **mezcla**: nunca borra ni pisa
 * lo que el usuario ya tenía; solo añade posts nuevos, etiquetas y, a un post sin categoría, la importada.
 * Así una lista compartida entre amigos se puede reimportar cuantas veces se quiera: solo entra lo nuevo.
 */
class Transfer(
    private val db: FeedVaultDatabase,
    private val dao: PostDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [categoryIds] null = todo (con lo que no tiene categoría); si no, solo los posts de esas categorías. */
    suspend fun export(categoryIds: Set<Long>?): TransferFile {
        val categories = dao.categories()
        val byId = categories.associateBy { it.id }
        val tags = dao.tagNames().groupBy({ it.postId }, { it.name })
        val posts = dao.postsForExport().filter { categoryIds == null || it.categoryId in categoryIds }
        val usedCategories = if (categoryIds == null) categories else categories.filter { it.id in categoryIds }
        return TransferFile(
            categories = usedCategories.map { TransferCategory(it.name, it.colorArgb, it.icon) },
            posts = posts.map { p ->
                TransferPost(
                    url = p.originalUrl, network = p.network.name, title = p.title, text = p.text, author = p.authorName,
                    handle = p.authorHandle, publishedAt = p.publishedAt, savedAt = p.savedAt, category = p.categoryId?.let(byId::get)?.name,
                    tags = tags[p.id].orEmpty(), favorite = p.favorite, note = p.note, flair = p.flair,
                )
            },
            createdAt = now(),
        )
    }

    suspend fun preview(file: TransferFile): ImportPreview {
        var discarded = file.skipped
        val entries = LinkedHashMap<String, TransferPost>()
        for (p in file.posts) {
            val url = UrlNormalizer.canonicalize(p.url)
            if (url == null) discarded++ else entries.putIfAbsent(url, p)
        }
        val existingUrls = entries.keys.filterTo(HashSet()) { dao.findByUrl(it) != null }
        val mine = dao.categories().map { it.name.key() }.toSet()
        // Las categorías declaradas y las que solo aparecen en los posts (un CSV hecho a mano), sin repetir.
        val names = (file.categories.map { it.name } + entries.values.mapNotNull { it.category }).distinctBy { it.key() }
        val perCategory = names.map { name ->
            val urls = entries.filterValues { it.category?.key() == name.key() }.keys
            CategoryPreview(name, name.key() in mine, newPosts = urls.count { it !in existingUrls }, existing = urls.count { it in existingUrls })
        }
        return ImportPreview(
            file, perCategory, uncategorized = entries.values.count { it.category == null },
            newPosts = entries.size - existingUrls.size, existing = existingUrls.size, discarded = discarded,
        ).also { it.entries = entries.toList() }
    }

    /**
     * Importa los posts de las categorías [selected] (y los que no tienen, si [includeUncategorized]).
     * @return ids de los posts **nuevos**, para ofrecer «Recuperar medios».
     */
    suspend fun import(
        preview: ImportPreview, selected: Set<String>, onConflict: CategoryConflict, includeUncategorized: Boolean,
        duplicates: DuplicateMode = DuplicateMode.SKIP,
    ): List<Long> =
        db.withTransaction {
            val wanted = selected.map { it.key() }.toSet()
            val declared = preview.file.categories.associateBy { it.name.key() }
            val resolved = HashMap<String, Long>() // nombre del archivo (key) → id aquí
            val merged = HashSet<Long>() // categorías tuyas que reciben el archivo (las que REPLACE puede vaciar)
            val touched = HashSet<Long>() // posts del archivo que se han importado o actualizado
            suspend fun categoryId(name: String): Long = resolved.getOrPut(name.key()) {
                val all = dao.categories()
                val same = all.firstOrNull { it.name.key() == name.key() }
                if (same != null && onConflict == CategoryConflict.MERGE) return@getOrPut same.id.also(merged::add)
                val taken = all.map { it.name.key() }.toSet()
                val finalName = if (same == null) name else generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it.key() !in taken }
                val source = declared[name.key()]
                dao.insertCategory(
                    Category(
                        name = finalName, colorArgb = source?.colorArgb ?: CategoryHue.Tide.seedArgb, icon = source?.icon,
                        position = (all.maxOfOrNull { it.position } ?: -1) + 1,
                    ),
                )
            }

            val created = mutableListOf<Long>()
            for ((url, p) in preview.entries) {
                val category = p.category
                if (category == null && !includeUncategorized) continue
                if (category != null && category.key() !in wanted) continue
                val existing = dao.findByUrl(url)
                // La categoría se resuelve (y, con «Crear copia», se crea) solo si algún post va a entrar en ella:
                // reimportar lo que ya tienes no deja «GTA VI (3)» vacías.
                val overwrite = existing != null && duplicates != DuplicateMode.SKIP
                val id = if (existing != null && overwrite) {
                    dao.update(
                        existing.copy(
                            title = p.title ?: existing.title, text = p.text ?: existing.text,
                            authorName = p.author ?: existing.authorName, authorHandle = p.handle ?: existing.authorHandle,
                            publishedAt = p.publishedAt ?: existing.publishedAt, note = p.note ?: existing.note,
                            favorite = p.favorite, flair = p.flair ?: existing.flair,
                            categoryId = category?.let { categoryId(it) } ?: existing.categoryId,
                        ),
                    )
                    if (p.tags.isNotEmpty()) dao.clearTags(existing.id)
                    existing.id
                } else if (existing != null) {
                    if (existing.categoryId == null && category != null) dao.setCategory(existing.id, categoryId(category))
                    existing.id
                } else {
                    val catId = category?.let { categoryId(it) }
                    dao.insertOrGetId(
                        Post(
                            canonicalUrl = url, originalUrl = p.url, network = Network.fromCanonicalUrl(url), title = p.title, text = p.text,
                            authorName = p.author, authorHandle = p.handle, authorAvatarPath = null, publishedAt = p.publishedAt,
                            savedAt = now(), status = SaveStatus.PARTIAL, failureReason = REASON_IMPORTED, categoryId = catId,
                            favorite = p.favorite, note = p.note, flair = p.flair,
                        ),
                    ).also(created::add)
                }
                p.tags.mapNotNull(::cleanTagName).forEach { dao.addTag(PostTagCrossRef(id, dao.tagId(it))) }
                touched += id
            }
            if (duplicates == DuplicateMode.REPLACE) {
                for (catId in merged) dao.postIdsIn(catId).filter { it !in touched }.forEach { dao.setCategory(it, null) }
            }
            created
        }

    /** Comparar nombres sin mayúsculas. ROOT: con el idioma del móvil en turco, «I» no pasaría a «i». */
    private fun String.key() = trim().lowercase(Locale.ROOT)
}
