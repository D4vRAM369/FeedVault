package com.d4vram.feedvault.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.save.SaveRepository
import com.d4vram.feedvault.ui.components.PostUi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ReaderState(
    val item: PostUi,
    val tags: List<Tag>,
    val mediaBytes: Long,
)

/** Estado del lector: null = cargando; [Gone] = el post ya no existe (se borró). */
sealed interface ReaderUi {
    data object Loading : ReaderUi
    data object Gone : ReaderUi
    data class Ready(val state: ReaderState) : ReaderUi
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val postId: Long,
    postDao: PostDao,
    private val vault: VaultRepository,
    private val saver: SaveRepository,
    translation: com.d4vram.feedvault.translate.Translation? = null,
) : ViewModel() {
    /** «Traducir» del lector (null en tests que no lo usan). */
    val translator = translation?.let { ReaderTranslation(it, viewModelScope) }

    init {
        viewModelScope.launch { vault.markOpened(postId) }
    }

    private val post = postDao.observeWithMedia(postId)

    private val category = post.map { it?.post?.categoryId }.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf<Category?>(null) else postDao.observeCategory(id)
    }

    private val bytes = post.map { it?.media?.map { m -> m.localPath } }.distinctUntilChanged().mapLatest { vault.mediaBytes(postId) }

    val ui: StateFlow<ReaderUi> = combine(post, category, postDao.observeTagsFor(postId), bytes) { p, c, tags, b ->
        if (p == null) {
            ReaderUi.Gone
        } else {
            ReaderUi.Ready(ReaderState(PostUi(p.post, p.media.sortedBy { it.position }, c), tags, b))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderUi.Loading)

    fun setFavorite(favorite: Boolean) = viewModelScope.launch { vault.setFavorite(postId, favorite) }
    fun setArchived(archived: Boolean) = viewModelScope.launch { vault.setArchived(postId, archived) }
    fun setNote(note: String) = viewModelScope.launch { vault.setNote(postId, note) }
    fun setText(text: String) = viewModelScope.launch { vault.setText(postId, text) }
    fun retry() = viewModelScope.launch { saver.retry(postId) }
    fun pause() = viewModelScope.launch { saver.pause(postId) }

    /** Borra y avisa al acabar (para cerrar el lector solo cuando ya no está). */
    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        vault.delete(postId)
        onDone()
    }
}
