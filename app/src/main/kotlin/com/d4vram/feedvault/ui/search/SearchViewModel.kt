package com.d4vram.feedvault.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.ui.components.PostUi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class SearchFilters(val favoritesOnly: Boolean = false, val withMedia: Boolean = false)

/** Resultados: null = no hay consulta (se muestran las recientes). */
data class SearchState(val query: String, val results: List<PostUi>?, val filters: SearchFilters, val total: Int)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(postDao: PostDao, private val recent: RecentSearches) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val filters = MutableStateFlow(SearchFilters())
    val recentSearches: StateFlow<List<String>> = recent.items

    // 200 ms sin teclear antes de consultar: con 5.000 posts cada consulta FTS tarda poco, pero no hace falta una por letra.
    private val hits = _query.debounce(200).map { it.trim() }.distinctUntilChanged().flatMapLatest { q ->
        val fts = SearchQuery.toFts(q)
        if (fts == null) flowOf<Pair<String, List<PostWithMedia>>?>(null) else postDao.observeSearch(fts).map { q to it }
    }

    private val categories = postDao.observeCategories().map { list -> list.associateBy(Category::id) }

    val state: StateFlow<SearchState> = combine(hits, categories, filters, postDao.observeCount()) { hit, byId, f, total ->
        val results = hit?.second?.map { PostUi.from(it, byId) }?.filter { item ->
            (!f.favoritesOnly || item.post.favorite) && (!f.withMedia || item.media.isNotEmpty())
        }
        SearchState(hit?.first.orEmpty(), results, f, total)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState("", null, SearchFilters(), 0))

    fun setQuery(q: String) { _query.value = q }
    fun clearQuery() { _query.value = "" }
    fun toggleFavorites() = filters.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    fun toggleMedia() = filters.update { it.copy(withMedia = !it.withMedia) }

    /** Al lanzar la búsqueda (teclado) o abrir un resultado: así «Recientes» guarda lo que sirvió. */
    fun rememberQuery() = recent.add(_query.value)
    fun clearRecent() = recent.clear()
}
