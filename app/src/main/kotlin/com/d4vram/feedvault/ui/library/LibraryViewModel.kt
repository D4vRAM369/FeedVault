package com.d4vram.feedvault.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.AppSettings
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.save.SaveRepository
import com.d4vram.feedvault.ui.components.PostUi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.comparisons.compareByDescending

/** Filtros de la biblioteca (SPEC §5: red, categoría, etiqueta, favoritos). */
data class LibraryFilters(
    val favoritesOnly: Boolean = false,
    val network: Network? = null,
    val tagId: Long? = null,
    val categoryId: Long? = null,
    /** Solo lo archivado. Sin este filtro lo archivado no sale en Inicio (RF-14). */
    val archivedOnly: Boolean = false,
    /** Solo lo que no quedó como copia completa (PARCIAL o FALLIDO), para reintentarlo mientras el original siga en línea. */
    val incompleteOnly: Boolean = false,
    /** Solo los Rescatados: el original ya no está disponible (D-074). ponytail: no se recuerda al cerrar la app. */
    val rescuedOnly: Boolean = false,
) {
    /** Sin el filtro de etiqueta si esa etiqueta ya no está en ningún post (se borró o se quitó de todos). */
    fun withExistingTag(taggedIds: Set<Long>): LibraryFilters = if (tagId == null || tagId in taggedIds) this else copy(tagId = null)

    val any: Boolean get() = favoritesOnly || network != null || tagId != null || categoryId != null || archivedOnly || incompleteOnly || rescuedOnly

    companion object {
        /** [categoryId] especial: los posts sin categoría (Room nunca da ids negativos). */
        const val UNCATEGORIZED = -1L
    }
}

/** Cómo ordenan los posts en la Biblioteca (SPEC §5: más recientes/más antiguos y demás). */
enum class LibrarySort {
    RECENT_FIRST, OLDEST_FIRST, NETWORK, FAVORITES_FIRST
}

data class LibraryState(
    val total: Int,
    val posts: List<PostUi>,
    val categories: List<Category>,
    val tags: List<Tag>,
    /** tagId → posts que la llevan (para el filtro por etiqueta). */
    val tagCounts: Map<Long, Int> = emptyMap(),
    val networks: List<Network>,
    val filters: LibraryFilters,
    val mediaBytes: Long,
    val archivedCount: Int = 0,
    val incompleteCount: Int = 0,
    /** Rescatados fuera del archivo: el chip solo sale si hay alguno. */
    val rescuedCount: Int = 0,
    val uncategorizedCount: Int = 0,
    val sort: LibrarySort = LibrarySort.RECENT_FIRST,
)

/** Aplica los filtros (lógica pura, con tests). `tagsByPost`: postId → ids de sus etiquetas. */
fun List<PostUi>.filteredBy(filters: LibraryFilters, tagsByPost: Map<Long, Set<Long>>): List<PostUi> = filter { item ->
    item.post.archived == filters.archivedOnly &&
        (!filters.favoritesOnly || item.post.favorite) &&
        (!filters.incompleteOnly || item.incomplete) &&
        (!filters.rescuedOnly || item.post.goneAt != null) &&
        (filters.network == null || item.post.network == filters.network) &&
        (filters.categoryId == null || item.post.categoryId == filters.categoryId.takeUnless { it == LibraryFilters.UNCATEGORIZED }) &&
        (filters.tagId == null || tagsByPost[item.id]?.contains(filters.tagId) == true)
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val postDao: PostDao,
    private val vault: VaultRepository,
    private val saver: SaveRepository,
    private val settings: AppSettings,
) : ViewModel() {
    private val filters = MutableStateFlow(restoreFilters())

    private val _grid = MutableStateFlow(settings.libraryGrid)
    val grid: StateFlow<Boolean> = _grid.asStateFlow()

    private val sort = MutableStateFlow(restoreSort())
    val sortOrder: StateFlow<LibrarySort> = sort.asStateFlow()

    init {
        // Vista recordada: cada cambio de filtros, orden o rejilla/lista se guarda para la próxima apertura.
        viewModelScope.launch { filters.collect { saveFilters(it) } }
        // Un filtro por una etiqueta que ya no existe dejaría la lista vacía y el chip sin nombre (y se recordaría).
        viewModelScope.launch {
            postDao.observeTagLinks().collect { links -> filters.update { it.withExistingTag(links.mapTo(HashSet()) { l -> l.tagId }) } }
        }
        viewModelScope.launch { sort.collect { settings.librarySortName = it.name } }
        viewModelScope.launch { _grid.collect { settings.libraryGrid = it } }
    }

    private fun restoreSort(): LibrarySort =
        settings.librarySortName?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() } ?: LibrarySort.RECENT_FIRST

    private fun restoreFilters(): LibraryFilters = LibraryFilters(
        favoritesOnly = settings.libraryFavoritesOnly,
        network = settings.libraryNetworkName?.let { runCatching { Network.valueOf(it) }.getOrNull() },
        tagId = settings.libraryTagId.takeIf { it != Long.MIN_VALUE },
        categoryId = settings.libraryCategoryId.takeIf { it != Long.MIN_VALUE },
        archivedOnly = settings.libraryArchivedOnly,
        incompleteOnly = settings.libraryIncompleteOnly,
    )

    private fun saveFilters(f: LibraryFilters) {
        settings.libraryFavoritesOnly = f.favoritesOnly
        settings.libraryNetworkName = f.network?.name
        settings.libraryTagId = f.tagId ?: Long.MIN_VALUE
        settings.libraryCategoryId = f.categoryId ?: Long.MIN_VALUE
        settings.libraryArchivedOnly = f.archivedOnly
        settings.libraryIncompleteOnly = f.incompleteOnly
    }

    /** IDs seleccionados para acciones en bulk (mover a categoría / eliminar). Sobrevive a rotaciones. */
    private val selectedIds = MutableStateFlow(emptySet<Long>())
    val selected: StateFlow<Set<Long>> = selectedIds.asStateFlow()

    /** Modo selección activo (entra con pulsación larga en una tarjeta): los clics en tarjetas togglean en vez de abrir el lector. */
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

    fun setSelectionMode(active: Boolean) = _selectionMode.update { active }
    fun clearSelection() {
        selectedIds.update { emptySet() }
        setSelectionMode(false)
    }

    private val library = postDao.observeAllWithMedia()

    // Recalcula lo que ocupa el archivo solo cuando cambia el número de posts o de copias locales.
    private val mediaBytes = library
        .map { list -> list.size to list.sumOf { post -> post.media.count { it.localPath != null } } }
        .distinctUntilChanged()
        .mapLatest { vault.totalMediaBytes() }

    private val organization = combine(postDao.observeCategories(), postDao.observeTags(), postDao.observeTagLinks()) { c, t, l ->
        Triple(c, t, l.groupBy({ it.postId }, { it.tagId }).mapValues { it.value.toSet() })
    }

    /** null mientras se abre la base de datos (estado de carga del diseño). */
    val state: StateFlow<LibraryState?> = combine(library, organization, filters, mediaBytes, sort) { posts, (categories, tags, tagsByPost), f, bytes, s ->
        val byId = categories.associateBy { it.id }
        val all = posts.map { PostUi.from(it, byId) }
        val filtered = all.filteredBy(f, tagsByPost)
        val ordered = when (s) {
            LibrarySort.OLDEST_FIRST -> filtered.sortedBy { it.post.savedAt }
            LibrarySort.NETWORK -> filtered.sortedBy { it.post.network.name }
            LibrarySort.FAVORITES_FIRST -> filtered.sortedWith(
                compareByDescending<PostUi> { it.post.favorite }.thenByDescending { it.post.savedAt ?: 0L },
            )
            LibrarySort.RECENT_FIRST -> filtered.sortedByDescending { it.post.savedAt }
        }
        LibraryState(
            total = all.count { !it.post.archived },
            archivedCount = all.count { it.post.archived },
            incompleteCount = all.count { it.incomplete && !it.post.archived },
            rescuedCount = all.count { it.post.goneAt != null && !it.post.archived },
            uncategorizedCount = all.count { it.post.categoryId == null && !it.post.archived },
            posts = ordered,
            categories = categories,
            tags = tags.filter { tag -> tagsByPost.values.any { tag.id in it } },
            // Mismo criterio que la lista: en Inicio no cuentan los archivados; en Archivados, solo ellos.
            tagCounts = all.filter { it.post.archived == f.archivedOnly }.flatMap { tagsByPost[it.id].orEmpty() }.groupingBy { it }.eachCount(),
            networks = all.map { it.post.network }.distinct().sortedBy { it.ordinal },
            filters = f,
            mediaBytes = bytes,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleLayout() = _grid.update { !it }
    fun clearFilters() = filters.update { LibraryFilters() }
    fun toggleFavorites() = filters.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    fun toggleArchived() = filters.update { it.copy(archivedOnly = !it.archivedOnly) }
    fun toggleIncomplete() = filters.update { it.copy(incompleteOnly = !it.incompleteOnly) }
    fun toggleRescued() = filters.update { it.copy(rescuedOnly = !it.rescuedOnly) }
    /** Desde el aviso semanal de Rescatado. */
    fun showRescued() = filters.update { LibraryFilters(rescuedOnly = true) }
    fun setNetwork(network: Network?) = filters.update { it.copy(network = network) }
    fun setTag(tagId: Long?) = filters.update { it.copy(tagId = tagId) }
    fun toggleCategory(id: Long) = filters.update { it.copy(categoryId = if (it.categoryId == id) null else id) }
    /** Desde Categorías: muestra solo esa categoría (o [LibraryFilters.UNCATEGORIZED]) en Inicio. */
    fun showCategory(id: Long) = filters.update { LibraryFilters(categoryId = id) }

    fun showArchived() = filters.update { LibraryFilters(archivedOnly = true) }

    fun setSort(s: LibrarySort) = sort.update { s }

    /** Marca/desmarca un post para acciones en bulk. Devuelve si ahora está seleccionado. Si la selección queda vacía, sale del modo. */
    fun toggleSelection(id: Long): Boolean {
        selectedIds.update { ids -> if (ids.contains(id)) ids - id else ids + id }
        val now = selectedIds.value.contains(id)
        if (selectedIds.value.isEmpty()) setSelectionMode(false)
        return now
    }

    /**
     * Alterna la selección total de lo visible: si ya están todos los visibles marcados, desmarca todo (y sale
     * del modo); si no, marca los visibles.
     */
    fun toggleSelectAll(ids: Iterable<Long>) {
        val visible = ids.toSet()
        if (visible.isNotEmpty() && selectedIds.value.containsAll(visible)) {
            clearSelection()
        } else {
            selectedIds.update { visible }
            setSelectionMode(true)
        }
    }

    fun retry(postId: Long) = viewModelScope.launch { saver.retry(postId) }
    fun pause(postId: Long) = viewModelScope.launch { saver.pause(postId) }
    fun setFavorite(postId: Long, favorite: Boolean) = viewModelScope.launch { vault.setFavorite(postId, favorite) }

    /**
     * Mueve todos los seleccionados a [categoryId] (null = Sin categoría) y limpia la selección.
     * [onDone] recibe un «deshacer» que devuelve cada post a la categoría que tenía (pueden ser distintas).
     */
    fun moveSelectedTo(categoryId: Long?, onDone: (undo: () -> Unit) -> Unit = {}) = viewModelScope.launch {
        val ids = selectedIds.value
        if (ids.isEmpty()) return@launch
        val before = ids.associateWith { postDao.getById(it)?.categoryId }
        ids.forEach { vault.setCategory(it, categoryId) }
        clearSelection()
        onDone {
            viewModelScope.launch {
                // La categoría de antes pudo borrarse mientras se veía el aviso: volver a ella violaría la clave
                // foránea y cerraría la app. Esos posts quedan en «Sin ordenar», como al borrar una categoría.
                val alive = postDao.categories().mapTo(HashSet()) { it.id }
                before.forEach { (id, old) -> vault.setCategory(id, old?.takeIf { it in alive }) }
            }
        }
    }

    /** Envía los seleccionados a la papelera y limpia la selección. */
    fun deleteSelected() = viewModelScope.launch {
        val ids = selectedIds.value
        if (ids.isEmpty()) return@launch
        ids.forEach { vault.trash(it) }
        clearSelection()
    }

    /** Archiva (o desarchiva) todos los seleccionados y limpia la selección. [onDone] recibe el «deshacer». */
    fun setArchivedSelected(archived: Boolean, onDone: (undo: () -> Unit) -> Unit = {}) = viewModelScope.launch {
        val ids = selectedIds.value
        if (ids.isEmpty()) return@launch
        val before = ids.associateWith { postDao.getById(it)?.archived ?: !archived }
        ids.forEach { vault.setArchived(it, archived) }
        clearSelection()
        onDone { viewModelScope.launch { before.forEach { (id, old) -> vault.setArchived(id, old) } } }
    }
}
