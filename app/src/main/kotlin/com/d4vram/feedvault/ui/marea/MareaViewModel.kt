package com.d4vram.feedvault.ui.marea

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.d4vram.feedvault.AppSettings
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.OrganizeRepository
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostDao
import com.d4vram.feedvault.data.VaultRepository
import com.d4vram.feedvault.ui.components.PostUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Un post de la marea; [yearsAgo] > 0 si hoy es su aniversario de guardado. */
data class MareaItem(val item: PostUi, val yearsAgo: Int)

/**
 * Balance de la marea de hoy para la tarjeta del último post (C): cuántos volvieron, cuántos se aplazaron
 * y cuántos se soltaron. Cuenta toda la marea, también las tandas de «Traer otra marea».
 */
data class MareaSummary(val total: Int, val later: Int, val letGo: Int) {
    companion object {
        /** [library] = lo no archivado ni en la papelera: lo que falta de [ids] se soltó (o se borró). */
        fun of(ids: List<Long>, library: Map<Long, Post>, startOfToday: Long) = MareaSummary(
            total = ids.size,
            later = ids.count { id -> library[id]?.let { MareaPicker.isSnoozed(it, startOfToday) } == true },
            letGo = ids.count { it !in library },
        )
    }
}

data class MareaState(
    val items: List<MareaItem>,
    val summary: MareaSummary,
    /** Cuántos trae hoy la marea, sin filtrar por categoría. */
    val todayTotal: Int,
    val categories: List<Category>,
    val categoryId: Long?,
    /** Los ajustes de Marea dejan fuera algo: una marea vacía lo dice en vez de pedir que se guarden posts. */
    val narrowed: Boolean = false,
)

class MareaViewModel(
    private val dao: PostDao,
    private val organize: OrganizeRepository,
    private val vault: VaultRepository,
    private val settings: AppSettings,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val rescue: com.d4vram.feedvault.save.Rescue? = null,
    private val highlightDao: com.d4vram.feedvault.data.HighlightDao? = null,
) : ViewModel() {
    private val today = LocalDate.now(zone)
    private val categoryId = MutableStateFlow<Long?>(null)
    private val opened = mutableSetOf<Long>()

    // La lista del día se calcula una vez y se guarda: verla (markOpened) no debe reordenarla.
    // ponytail: si la app sigue abierta al cambiar de día, la marea nueva llega al volver a abrirla.
    // Cambiar la cantidad en Ajustes (M5) borra la lista guardada y la rehace con el tamaño nuevo.
    // «Traer otra marea» guarda la lista alargada y sube [batches] para volver a leerla.
    private val batches = MutableStateFlow(0)
    private val todayIds = combine(settings.mareaConfig, batches) { config, _ ->
        settings.mareaFor(today) ?: MareaPicker.pick(dao.observeLibrary().first().map { it.post }, today, zone, config)
            .also { settings.setMarea(today, it) }
    }
    private val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()

    /** null mientras carga. Lo archivado o borrado desaparece; «Deshacer» lo devuelve a su sitio. */
    val state: StateFlow<MareaState?> = combine(todayIds, dao.observeLibrary(), dao.observeCategories(), categoryId, settings.mareaConfig) { ids, library, cats, cat, config ->
        val byId = library.associateBy { it.post.id }
        val catsById = cats.associateBy { it.id }
        // Lo aplazado hoy sale ya; lo aplazado que hoy toca sí se ve.
        val all = ids.mapNotNull(byId::get).filterNot { MareaPicker.isSnoozed(it.post, startOfToday) }.map { p ->
            val years = if (MareaPicker.isAnniversary(p.post.savedAt, today, zone)) MareaPicker.yearsAgo(p.post.savedAt, today, zone) else 0
            MareaItem(PostUi.from(p, catsById), years)
        }
        MareaState(
            items = all.filter { cat == null || it.item.post.categoryId == cat },
            summary = MareaSummary.of(ids, byId.mapValues { it.value.post }, startOfToday),
            todayTotal = all.size,
            // Las categorías excluidas (E) no salen como filtro: nunca tendrían nada.
            categories = cats.filter { it.id !in config.excluded },
            categoryId = cat,
            narrowed = config.narrowed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Resumen semanal (D-078) para la tarjeta de la primera página. null si no hay (semana vacía, oculta con
     * «Ocultar» o aún cargando).
     */
    val week = MutableStateFlow<WeekSummary?>(null)
    private var weekLoaded = false

    /**
     * Se calcula la primera vez que se abre Marea, no al crear el ViewModel: este nace con la app y la lectura
     * de toda la biblioteca competía con la carga de la Biblioteca al arrancar.
     */
    fun loadWeek() {
        val hl = highlightDao ?: return
        if (weekLoaded) return
        weekLoaded = true
        viewModelScope.launch {
            val summary = WeekSummary.load(dao, hl, settings, today, zone, java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek)
            if (!summary.isEmpty && !settings.weekHidden(summary.end)) week.value = summary
        }
    }

    /** «Ocultar»: hasta la semana siguiente. */
    fun hideWeek() {
        week.value?.let { settings.hideWeek(it.end) }
        week.value = null
    }

    /** Pestaña de Marea: false = posts, true = subrayados (mockup 3A). */
    val showHighlights = MutableStateFlow(false)

    /** ¿Hay algún subrayado? Sin ninguno, el selector Posts · Subrayados no sale (sería ruido). */
    val hasHighlights: StateFlow<Boolean> = (highlightDao?.observeCount() ?: kotlinx.coroutines.flow.flowOf(0))
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // Como la de posts: se sortea una vez al día y se guarda, para que verla no la reordene.
    private val todayHighlightIds = settings.mareaConfig.map { config ->
        settings.mareaHighlightsFor(today) ?: MareaPicker.pickHighlights(highlightDao?.all().orEmpty(), today, zone, config)
            .also { settings.setMareaHighlights(today, it) }
    }

    /** Subrayados de hoy que siguen ahí (quitados o aplazados salen). null mientras carga. */
    val highlightState: StateFlow<List<com.d4vram.feedvault.data.HighlightWithPost>?> =
        combine(todayHighlightIds, highlightDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())) { ids, all ->
            val byId = all.associateBy { it.highlight.id }
            ids.mapNotNull(byId::get).filterNot { (it.highlight.snoozedUntil ?: 0L) > startOfToday }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var highlightPage = 0
    private val seenHighlights = mutableSetOf<Long>()

    fun highlightSeen(id: Long) {
        if (seenHighlights.add(id)) viewModelScope.launch { highlightDao?.markSeen(listOf(id), System.currentTimeMillis()) }
    }

    fun laterHighlight(id: Long, days: Int = MareaPicker.SNOOZE_DAYS) =
        viewModelScope.launch { highlightDao?.snooze(id, MareaPicker.snoozeUntil(today, zone, days)) }

    fun undoLaterHighlight(id: Long) = viewModelScope.launch { highlightDao?.snooze(id, null) }

    fun removeHighlight(h: com.d4vram.feedvault.data.Highlight) = viewModelScope.launch { highlightDao?.delete(h.id) }
    fun restoreHighlight(h: com.d4vram.feedvault.data.Highlight) = viewModelScope.launch { highlightDao?.insert(h) }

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
        if (opened.add(postId)) viewModelScope.launch {
            vault.markOpened(postId)
            rescue?.checkOnOpen(postId) // Rescatado: ¿sigue el original?
        }
    }

    fun setFavorite(postId: Long, favorite: Boolean) = viewModelScope.launch { vault.setFavorite(postId, favorite) }
    fun letGo(postId: Long) = viewModelScope.launch { organize.setArchived(postId, true) }
    /** Post al que saltar cuando vuelva a la lista (tras «Deshacer»); la pantalla lo consume. */
    var focusId: Long? = null

    /** Añade otra tanda detrás de lo visto hoy; [onNone] si ya no queda nada que pueda volver. */
    fun bringMore(onNone: () -> Unit) = viewModelScope.launch {
        val shown = settings.mareaFor(today) ?: return@launch
        val more = MareaPicker.more(dao.observeLibrary().first().map { it.post }, shown, today, zone, settings.mareaConfig.value)
        if (more.isEmpty()) onNone() else {
            settings.setMarea(today, shown + more)
            batches.update { it + 1 }
        }
    }

    /** «Otra vez más tarde» (M2): sale de la marea de hoy y vuelve dentro de [days] días (3 con un toque). */
    fun later(postId: Long, days: Int = MareaPicker.SNOOZE_DAYS) =
        viewModelScope.launch { dao.setSnoozedUntil(postId, MareaPicker.snoozeUntil(today, zone, days)) }

    fun undoLater(postId: Long) {
        focusId = postId
        viewModelScope.launch { dao.setSnoozedUntil(postId, null) }
    }

    fun undoLetGo(postId: Long) {
        focusId = postId // el pager se quedó en el vecino: al reaparecer, se vuelve a este
        viewModelScope.launch { organize.setArchived(postId, false) }
    }
}
