package com.d4vram.feedvault.data

/** Ordenar lo guardado: categorías, etiquetas y archivo. Todo cabe en el esquema v1. */
class OrganizeRepository(private val dao: PostDao) {
    suspend fun moveTo(postId: Long, categoryId: Long?) = dao.setCategory(postId, categoryId)

    /** «Soltar» en Marea: sale de Inicio y de Marea, sigue en la búsqueda. */
    suspend fun setArchived(postId: Long, archived: Boolean) = dao.setArchived(postId, archived)

    suspend fun setTagged(postId: Long, tagId: Long, tagged: Boolean) =
        if (tagged) dao.addTag(PostTagCrossRef(postId, tagId)) else dao.removeTag(postId, tagId)

    /** Crea la etiqueta (o reutiliza la que ya se llama así) y, si hay post, se la pone. null si el nombre no vale. */
    suspend fun createTag(name: String, postId: Long? = null): Long? {
        val clean = cleanTagName(name) ?: return null
        val id = dao.tagId(clean)
        postId?.let { dao.addTag(PostTagCrossRef(it, id)) }
        return id
    }

    /**
     * Renombra; si ya existe otra con ese nombre, las fusiona en esa (un nombre = una etiqueta).
     * @return true si hubo fusión.
     */
    suspend fun renameTag(id: Long, name: String): Boolean {
        val clean = cleanTagName(name) ?: return false
        val existing = dao.findTag(clean)
        if (existing != null && existing.id != id) {
            dao.mergeTags(from = id, into = existing.id)
            return true
        }
        dao.renameTag(id, clean)
        return false
    }

    suspend fun mergeTags(from: Long, into: Long) = dao.mergeTags(from, into)
    suspend fun deleteTag(id: Long) = dao.deleteTag(id)

    /** Nueva (id null) va al final de la lista; editar conserva su posición. */
    suspend fun saveCategory(id: Long?, name: String, colorArgb: Int, icon: String?): Long? {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return null
        val all = dao.categories()
        if (id == null) {
            return dao.insertCategory(Category(name = clean, colorArgb = colorArgb, icon = icon, position = (all.maxOfOrNull { it.position } ?: -1) + 1))
        } else {
            all.firstOrNull { it.id == id }?.let { dao.updateCategories(listOf(it.copy(name = clean, colorArgb = colorArgb, icon = icon))) }
            return id
        }
    }

    /** Sus posts quedan «Sin ordenar» (ON DELETE SET NULL). */
    suspend fun deleteCategory(id: Long) = dao.deleteCategory(id)

    suspend fun moveCategory(id: Long, delta: Int) {
        val before = dao.categories()
        val after = before.reordered(id, delta)
        dao.updateCategories(after.filterIndexed { i, c -> before.getOrNull(i) != c })
    }
}

/** Quita «#» y espacios de los lados; vacío → null. */
fun cleanTagName(name: String): String? = name.trim().trimStart('#').trim().takeIf { it.isNotEmpty() }

/**
 * Mueve la categoría [id] [delta] puestos (−1 arriba, +1 abajo) y renumera `position` 0…n-1.
 * Fuera de los bordes no hace nada. Lógica pura, con tests.
 */
fun List<Category>.reordered(id: Long, delta: Int): List<Category> {
    val from = indexOfFirst { it.id == id }
    if (from == -1) return this
    val to = (from + delta).coerceIn(0, lastIndex)
    val list = toMutableList()
    list.add(to, list.removeAt(from))
    return list.mapIndexed { i, c -> if (c.position == i) c else c.copy(position = i) }
}
