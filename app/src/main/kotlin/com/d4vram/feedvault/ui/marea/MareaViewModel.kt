package com.d4vram.feedvault.ui.marea

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.AppSettings
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.OrganizeRepository
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.ui.components.PostUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Un post de la marea; [yearsAgo] > 0 si hoy es su aniversario de guardado. */
data class MareaItem(val item: PostUi, val yearsAgo: Int)

data class MareaState(
    val items: List<MareaItem>,
    /** Cuántos trae hoy la marea, sin filtrar por categoría. */
    val todayTotal: Int,
    val categories: List<Category>,
    val categoryId: Long?,
)

class MareaViewModel(
    private val dao: PostDao,
    private val organize: OrganizeRepository,
    private val vault: VaultRepository,
    private val settings: AppSettings,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val today = LocalDate.now(zone)
    private val categoryId = MutableStateFlow<Long?>(null)
    private val opened = mutableSetOf<Long>()

    // La lista del día se calcula una vez y se guarda: verla (markOpened) no debe reordenarla.
    // ponytail: si la app sigue abierta al cambiar de día, la marea nueva llega al volver a abrirla.
    private val todayIds = flow {
        emit(
            settings.mareaFor(today) ?: MareaPicker.pick(dao.observeLibrary().first().map { it.post }, today, zone)
                .also { settings.setMarea(today, it) },
        )
    }

    /** null mientras carga. Lo archivado o borrado desaparece; «Deshacer» lo devuelve a su sitio. */
    val state: StateFlow<MareaState?> = combine(todayIds, dao.observeLibrary(), dao.observeCategories(), categoryId) { ids, library, cats, cat ->
        val byId = library.associateBy { it.post.id }
        val catsById = cats.associateBy { it.id }
        val all = ids.mapNotNull(byId::get).map { p ->
            val years = if (MareaPicker.isAnniversary(p.post.savedAt, today, zone)) MareaPicker.yearsAgo(p.post.savedAt, today, zone) else 0
            MareaItem(PostUi.from(p, catsById), years)
        }
        MareaState(
            items = all.filter { cat == null || it.item.post.categoryId == cat },
            todayTotal = all.size,
            categories = cats,
            categoryId = cat,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Post en pantalla. Vive aquí y no en el pager: al abrir el lector o cambiar de pestaña Marea sale
     * de la composición y su estado se pierde; al volver, se sigue por el mismo post.
     */
    var page = 0

    fun selectCategory(id: Long?) {
        page = 0 // otra lista: se empieza por el primero
        focusId = null // un «Deshacer» pendiente no debe hacer saltar la lista nueva
        categoryId.update { if (it == id) null else id }
    }

    /** Cuenta como apertura la primera vez que se ve cada post en esta visita. */
    fun seen(postId: Long) {
        if (opened.add(postId)) viewModelScope.launch { vault.markOpened(postId) }
    }

    fun setFavorite(postId: Long, favorite: Boolean) = viewModelScope.launch { vault.setFavorite(postId, favorite) }
    fun letGo(postId: Long) = viewModelScope.launch { organize.setArchived(postId, true) }
    /** Post al que saltar cuando vuelva a la lista (tras «Deshacer»); la pantalla lo consume. */
    var focusId: Long? = null

    fun undoLetGo(postId: Long) {
        focusId = postId // el pager se quedó en el vecino: al reaparecer, se vuelve a este
        viewModelScope.launch { organize.setArchived(postId, false) }
    }
}
