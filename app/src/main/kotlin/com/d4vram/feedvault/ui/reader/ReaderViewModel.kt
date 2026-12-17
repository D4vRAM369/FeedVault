package com.d4vram.feedvault.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.Tag
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.save.ExtractWorker
import com.d4vram.feedvault.save.RegenReport
import com.d4vram.feedvault.save.SaveRepository
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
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

sealed interface RegenUi {
    data object Running : RegenUi
    data class Done(val report: RegenReport) : RegenUi
}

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
    private val workManager: WorkManager,
    translation: com.d4vram.feedvault.translate.Translation? = null,
    rescue: com.d4vram.feedvault.save.Rescue? = null,
    private val highlightDao: com.d4vram.feedvault.data.HighlightDao? = null,
) : ViewModel() {
    /** «Traducir» del lector (null en tests que no lo usan). */
    val translator = translation?.let { ReaderTranslation(it, viewModelScope) }

    init {
        viewModelScope.launch { vault.markOpened(postId) }
        // Rescatado: ¿sigue el original? En segundo plano; si cambia, el lector lo ve por el Flow del post.
        rescue?.let { r -> viewModelScope.launch { r.checkOnOpen(postId) } }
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

    /** Subrayados del post (vacío en tests que no los usan). */
    val highlights: StateFlow<List<com.d4vram.feedvault.data.Highlight>> =
        (highlightDao?.observeFor(postId) ?: flowOf(emptyList())).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** [onAdded] recibe el subrayado ya con su id (para abrir su nota enseguida si se pidió). */
    fun addHighlight(quote: String, color: Int, onAdded: (com.d4vram.feedvault.data.Highlight) -> Unit = {}) = viewModelScope.launch {
        val dao = highlightDao ?: return@launch
        val h = com.d4vram.feedvault.data.Highlight(postId = postId, quote = quote, color = color, createdAt = System.currentTimeMillis())
        onAdded(h.copy(id = dao.insert(h)))
    }
    fun setHighlightColor(id: Long, color: Int) = viewModelScope.launch { highlightDao?.setColor(id, color) }
    fun setHighlightNote(id: Long, note: String) = viewModelScope.launch { highlightDao?.setNote(id, note.trim().takeIf { it.isNotEmpty() }) }
    fun deleteHighlight(id: Long) = viewModelScope.launch { highlightDao?.delete(id) }
    /** «Deshacer» tras quitarlo: vuelve con el mismo id, color, nota y fecha. */
    fun restoreHighlight(h: com.d4vram.feedvault.data.Highlight) = viewModelScope.launch { highlightDao?.insert(h) }

    fun setFavorite(favorite: Boolean) = viewModelScope.launch { vault.setFavorite(postId, favorite) }
    fun setArchived(archived: Boolean) = viewModelScope.launch { vault.setArchived(postId, archived) }
    fun setNote(note: String) = viewModelScope.launch { vault.setNote(postId, note) }
    fun setText(text: String) = viewModelScope.launch { vault.setText(postId, text) }
    fun retry() = viewModelScope.launch { saver.retry(postId) }

    /** Tras pulsar «Regenerar medios»: el trabajo en marcha y luego su informe, para el chip. null = no hay chip. */
    private val regenAsked = MutableStateFlow(false)
    val regen: StateFlow<RegenUi?> = regenAsked.flatMapLatest { asked ->
        if (!asked) flowOf(null) else workManager.getWorkInfosForUniqueWorkFlow(ExtractWorker.workName(postId)).map { infos ->
            val work = infos.lastOrNull() ?: return@map null
            when {
                !work.state.isFinished -> RegenUi.Running
                work.state == WorkInfo.State.SUCCEEDED -> RegenReport.from(work.outputData)?.let { RegenUi.Done(it) }
                else -> null // cancelado (otro Regenerar o Pausa)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun regenerate() = viewModelScope.launch {
        regenAsked.value = false
        saver.regenerate(postId)
        regenAsked.value = true
    }

    fun dismissRegen() { regenAsked.value = false }
    fun pause() = viewModelScope.launch { saver.pause(postId) }

    /** Borra y avisa al acabar (para cerrar el lector solo cuando ya no está). */
    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        vault.trash(postId)
        onDone()
    }
}
