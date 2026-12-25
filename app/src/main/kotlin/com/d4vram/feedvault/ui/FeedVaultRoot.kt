package com.d4vram.feedvault.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.d4vram.feedvault.ui.organize.OrganizeMode
import com.d4vram.feedvault.ui.organize.OrganizeSheet
import com.d4vram.feedvault.ui.organize.CategoriesScreen
import com.d4vram.feedvault.ui.settings.AboutScreen
import com.d4vram.feedvault.ui.onboarding.OnboardingScreen
import com.d4vram.feedvault.ui.settings.SettingsScreen
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.d4vram.feedvault.AppContainer
import com.d4vram.feedvault.BuildConfig
import com.d4vram.feedvault.R
import com.d4vram.feedvault.share.ShareActivity
import com.d4vram.feedvault.ui.components.FvIcon
import com.d4vram.feedvault.ui.components.PostActions
import com.d4vram.feedvault.ui.library.LibraryScreen
import com.d4vram.feedvault.ui.library.LibraryViewModel
import com.d4vram.feedvault.ui.reader.ReaderActions
import com.d4vram.feedvault.ui.reader.ReaderScreen
import com.d4vram.feedvault.ui.reader.ReaderViewModel
import com.d4vram.feedvault.ui.search.SearchScreen
import com.d4vram.feedvault.ui.search.SearchViewModel
import com.d4vram.feedvault.ui.theme.Motion
import com.d4vram.feedvault.ui.marea.MareaActions
import com.d4vram.feedvault.ui.marea.MareaScreen
import com.d4vram.feedvault.ui.marea.MareaViewModel

/** Pestañas de la barra inferior. */
private enum class Tab { LIBRARY, MAREA, SEARCH }

/** Pantallas que tapan las pestañas (se abren desde la cabecera de la Biblioteca o desde Ajustes). */
private enum class Overlay { CATEGORIES, SETTINGS, ABOUT, ONBOARDING, TIPS, TRASH, STORAGE, COMPRESSION, UPDATER_INTRO, TRANSLATION, TRANSLATION_INTRO, WEB_INTRO, MAREA_SETTINGS, RESCUE_SETTINGS, RESCUE_INTRO, HIGHLIGHTS, HIGHLIGHT_INTRO, WEEK }

private val OverlaySaver = Saver<List<Overlay>, String>(
    save = { list -> list.joinToString(",") { it.name } },
    restore = { s -> s.split(',').filter { it.isNotEmpty() }.map(Overlay::valueOf) },
)

/**
 * Raíz de la UI. Navegación con estado propio (dos pestañas + el lector encima): no justifica aún
 * navigation-compose; si crecen las pantallas (ajustes, categorías, Marea), se migra.
 */
@Composable
fun FeedVaultRoot(
    container: AppContainer, openPost: Long? = null, startOnMarea: Boolean = false, showRescued: Boolean = false,
    showWeek: Boolean = false, mareaPost: Long? = null,
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(if (startOnMarea) Tab.MAREA else Tab.LIBRARY) }
    var readerId by rememberSaveable { mutableStateOf(openPost) }
    /** Pila de pantallas encima de las pestañas (Ajustes → Categorías vuelve a Ajustes). */
    var overlays by rememberSaveable(stateSaver = OverlaySaver) { mutableStateOf(emptyList<Overlay>()) }
    val overlay = overlays.lastOrNull()
    // Novedades de la versión: tras actualizar, no en una instalación nueva (ahí ya está la introducción).
    var whatsNew by rememberSaveable { mutableStateOf(container.settings.onboardingDone && container.settings.notesSeenVersion < BuildConfig.VERSION_CODE) }
    // Invitación al grupo de Telegram y, al cerrarla, las novedades. null = aún no se sabe si toca.
    var invite by rememberSaveable { mutableStateOf<Boolean?>(null) }
    suspend fun inviteDue(direct: Boolean) = com.d4vram.feedvault.ui.components.telegramInviteDue(
        opened = container.settings.telegramGroupOpened, onboardingDone = container.settings.onboardingDone, direct = direct,
        posts = container.postDao.observeCount().first(), shown = container.settings.telegramInviteShown,
        lastDay = container.settings.telegramInviteDay, today = java.time.LocalDate.now().toEpochDay(),
    )
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (invite == null) invite = inviteDue(direct = openPost != null || startOnMarea || showRescued || showWeek || mareaPost != null)
    }
    // Primera vez: la introducción tapa la Biblioteca hasta que se acaba o se salta.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!container.settings.onboardingDone) container.settings.notesSeenVersion = BuildConfig.VERSION_CODE
        if (!container.settings.onboardingDone && Overlay.ONBOARDING !in overlays) overlays = overlays + Overlay.ONBOARDING
        // Quien ya usaba FeedVault y actualiza a mano a la 1.5.0 ve una vez la página del actualizador (solo build de GitHub).
        else {
            if (BuildConfig.SELF_UPDATE && !container.settings.updaterIntroSeen && Overlay.UPDATER_INTRO !in overlays) overlays = overlays + Overlay.UPDATER_INTRO
            // Y la de traducir (1.6.0): debajo de la del actualizador, se ve al cerrarla.
            if (!container.settings.translationIntroSeen && Overlay.TRANSLATION_INTRO !in overlays) overlays = listOf(Overlay.TRANSLATION_INTRO) + overlays
            // Y la de guardar cualquier web (2.0), debajo de las anteriores.
            if (!container.settings.webIntroSeen && Overlay.WEB_INTRO !in overlays) overlays = listOf(Overlay.WEB_INTRO) + overlays
            if (!container.settings.rescueIntroSeen && Overlay.RESCUE_INTRO !in overlays) overlays = listOf(Overlay.RESCUE_INTRO) + overlays
            if (!container.settings.highlightIntroSeen && Overlay.HIGHLIGHT_INTRO !in overlays) overlays = listOf(Overlay.HIGHLIGHT_INTRO) + overlays
        }
    }
    val push: (Overlay) -> Unit = { overlays = overlays + it }
    val pop: () -> Unit = { overlays = overlays.dropLast(1) }
    var organizing by rememberSaveable { mutableStateOf<Pair<Long, OrganizeMode>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val movedTo = stringResource(R.string.moved_to, "%s")
    val unsorted = stringResource(R.string.category_unsorted)
    val undoLabel = stringResource(R.string.action_undo)
    val highlightRemoved = stringResource(R.string.highlight_removed)
    /** Aviso abajo; con [undo], botón «Deshacer». Uno a la vez: el nuevo sustituye al anterior. */
    val notify: (String, (() -> Unit)?) -> Unit = { message, undo ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = undo?.let { undoLabel }, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    val library: LibraryViewModel = viewModel(factory = viewModelFactory {
        initializer { LibraryViewModel(container.postDao, container.vaultRepository, container.saveRepository, container.settings) }
    })
    // Aviso semanal de Rescatado: abre la Biblioteca con su filtro.
    androidx.compose.runtime.LaunchedEffect(showRescued) { if (showRescued) library.showRescued() }
    val search: SearchViewModel = viewModel(factory = viewModelFactory {
        initializer { SearchViewModel(container.postDao, container.recentSearches) }
    })

    val marea: MareaViewModel = viewModel(factory = viewModelFactory {
        initializer { MareaViewModel(container.postDao, container.organizeRepository, container.vaultRepository, container.settings, rescue = container.rescue, highlightDao = container.highlightDao) }
    })
    // Widget: Marea empieza por el post que enseñaba. Aviso semanal: «Tu semana» encima de Marea.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        mareaPost?.let { marea.focusId = it }
        if (showWeek && Overlay.WEEK !in overlays) overlays = overlays + Overlay.WEEK
    }
    val letGoDone = stringResource(R.string.marea_let_go_done)
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val noMore = stringResource(R.string.marea_no_more)

    val postActions = PostActions(
        open = { readerId = it },
        retry = { library.retry(it) },
        pause = { library.pause(it) },
        openOriginal = { context.openUrl(it) },
        toggleFavorite = { id, fav -> library.setFavorite(id, fav) },
        regenerate = { post ->
            if (com.d4vram.feedvault.save.PageCapture.supports(post.network)) {
                context.startActivity(com.d4vram.feedvault.share.CaptureActivity.intent(context, post.id, post.network, post.canonicalUrl))
            } else library.retry(post.id)
        },
    )

    BackHandler(enabled = readerId == null && overlay == null && tab != Tab.LIBRARY) { tab = Tab.LIBRARY }

    Box(Modifier.fillMaxSize()) {
    AnimatedContent(
        targetState = readerId to overlay,
        transitionSpec = {
            val spec = tween<androidx.compose.ui.unit.IntOffset>(Motion.CAROUSEL_MS, easing = Motion.TideEasing)
            if (targetState.first != null || (targetState.second != null && initialState.second == null)) {
                (slideInVertically(spec) { it / 8 } + fadeIn(tween(Motion.CAROUSEL_MS))) togetherWith fadeOut(tween(200))
            } else {
                fadeIn(tween(200)) togetherWith (slideOutVertically(spec) { it / 8 } + fadeOut(tween(Motion.CAROUSEL_MS)))
            }
        },
        label = "reader",
    ) { (id, shown) ->
        if (id != null) {
            BackHandler { readerId = null }
            val vm: ReaderViewModel = viewModel(key = "reader-$id", factory = viewModelFactory {
                initializer { ReaderViewModel(id, container.postDao, container.vaultRepository, container.saveRepository, container.workManager, container.translation, container.rescue, container.highlightDao) }
            })
            val ui by vm.ui.collectAsStateWithLifecycle()
            ReaderScreen(
                ui, vm,
                ReaderActions(
                    back = { readerId = null }, openOriginal = { context.openUrl(it) }, share = { context.shareUrl(it) },
                    organize = { mode -> organizing = id to mode },
                    completeFromPage = { postId, network, url ->
                        // X: se guarda sola en cuanto sale el tuit (solo hay que leer su texto); el resto, con el botón Guardar.
                        val auto = com.d4vram.feedvault.save.PageCapture.completesText(network)
                        context.startActivity(com.d4vram.feedvault.share.CaptureActivity.intent(context, postId, network, url, auto = auto))
                    },
                    // ponytail: el lector tapa los overlays, así que se cierra; volver de Consejos lleva a la lista.
                    openTips = { readerId = null; push(Overlay.TIPS) },
                    notify = notify,
                ),
            )
        } else if (shown != null) {
            BackHandler(onBack = pop)
            when (shown) {
                Overlay.CATEGORIES -> CategoriesScreen(
                    container, onBack = pop, notify = { notify(it, null) },
                    // Abrir una categoría: Inicio filtrado por ella, cerrando Categorías (y Ajustes si se llegó por ahí).
                    onOpen = { id -> library.showCategory(id); overlays = emptyList() },
                    onOpenArchived = { library.showArchived(); overlays = emptyList() },
                )
                Overlay.SETTINGS -> SettingsScreen(
                    container, onBack = pop,
                    onCategories = { push(Overlay.CATEGORIES) }, onIntro = { push(Overlay.ONBOARDING) }, onAbout = { push(Overlay.ABOUT) }, onTips = { push(Overlay.TIPS) }, onStorage = { push(Overlay.STORAGE) }, onCompression = { push(Overlay.COMPRESSION) }, onTranslation = { push(Overlay.TRANSLATION) }, onMarea = { push(Overlay.MAREA_SETTINGS) }, onRescue = { push(Overlay.RESCUE_SETTINGS) },
                )
                Overlay.ABOUT -> AboutScreen(onBack = pop)
                Overlay.TIPS -> com.d4vram.feedvault.ui.settings.TipsScreen(onBack = pop)
                Overlay.STORAGE -> com.d4vram.feedvault.ui.settings.StorageScreen(container, pop, { push(Overlay.COMPRESSION) }, { push(Overlay.TRASH) })
                Overlay.HIGHLIGHTS -> com.d4vram.feedvault.ui.highlights.HighlightsScreen(container.highlightDao, open = { readerId = it }, onBack = pop)
                Overlay.TRASH -> com.d4vram.feedvault.ui.settings.TrashScreen(container, pop)
                Overlay.COMPRESSION -> com.d4vram.feedvault.ui.settings.CompressionScreen(container, onBack = pop)
                Overlay.MAREA_SETTINGS -> com.d4vram.feedvault.ui.settings.MareaSettingsScreen(container, onBack = pop)
                Overlay.WEEK -> com.d4vram.feedvault.ui.marea.WeekScreen(container, open = { readerId = it }, onBack = pop)
                Overlay.RESCUE_SETTINGS -> com.d4vram.feedvault.ui.settings.RescueSettingsScreen(container, onBack = pop)
                Overlay.HIGHLIGHT_INTRO -> OnboardingScreen(onDone = { container.settings.highlightIntroSeen = true; pop() }, highlightsOnly = true)
                Overlay.RESCUE_INTRO -> OnboardingScreen(onDone = { container.settings.rescueIntroSeen = true; pop() }, rescueOnly = true, settings = container.settings)
                Overlay.TRANSLATION -> com.d4vram.feedvault.ui.settings.TranslationScreen(container, onBack = pop)
                Overlay.ONBOARDING -> OnboardingScreen(onDone = { container.settings.onboardingDone = true; container.settings.updaterIntroSeen = true; container.settings.translationIntroSeen = true; container.settings.webIntroSeen = true; container.settings.rescueIntroSeen = true; container.settings.highlightIntroSeen = true; pop() }, settings = container.settings)
                Overlay.WEB_INTRO -> OnboardingScreen(onDone = { container.settings.webIntroSeen = true; pop() }, webOnly = true)
                Overlay.TRANSLATION_INTRO -> OnboardingScreen(onDone = { container.settings.translationIntroSeen = true; pop() }, translationOnly = true)
                Overlay.UPDATER_INTRO -> OnboardingScreen(onDone = { container.settings.updaterIntroSeen = true; pop() }, updaterOnly = true)
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                bottomBar = {
                    BottomBar(tab) {
                        // Al pasar a Marea también puede tocar un recordatorio (la app puede llevar días abierta).
                        if (it == Tab.MAREA && tab != it && invite == false) scope.launch { invite = inviteDue(direct = false) }
                        tab = it
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize()) {
                    when (tab) {
                        Tab.LIBRARY -> {
                            val state by library.state.collectAsStateWithLifecycle()
                            val grid by library.grid.collectAsStateWithLifecycle()
                            LibraryScreen(
                                container, state = state, grid = grid, library = library, actions = postActions,
                                onToggleLayout = library::toggleLayout, onClearFilters = library::clearFilters,
                                onToggleFavorites = library::toggleFavorites, onToggleArchived = library::toggleArchived, onToggleIncomplete = library::toggleIncomplete, onToggleRescued = library::toggleRescued, onNetwork = library::setNetwork,
                                onTag = library::setTag, onCategory = library::toggleCategory,
                                onCategories = { push(Overlay.CATEGORIES) }, onSettings = { push(Overlay.SETTINGS) },
                                onHighlights = { push(Overlay.HIGHLIGHTS) },
                                contentPadding = padding, notify = notify,
                            )
                        }
                        Tab.MAREA -> {
                            val state by marea.state.collectAsStateWithLifecycle()
                            MareaScreen(
                                state, marea,
                                MareaActions(
                                    open = { readerId = it },
                                    organize = { id, mode -> organizing = id to mode },
                                    notifyLetGo = { undo -> notify(letGoDone, undo) },
                                    notifyLater = { days, undo -> notify(resources.getQuantityString(R.plurals.marea_later_done, days, days), undo) },
                                    bringMore = { marea.bringMore { notify(noMore, null) } },
                                    goToLibrary = { tab = Tab.LIBRARY },
                                    notifyHighlightRemoved = { undo -> notify(highlightRemoved, undo) },
                                    openWeek = { push(Overlay.WEEK) },
                                ),
                                contentPadding = padding,
                            )
                        }
                        Tab.SEARCH -> {
                            val query by search.query.collectAsStateWithLifecycle()
                            val state by search.state.collectAsStateWithLifecycle()
                            val recent by search.recentSearches.collectAsStateWithLifecycle()
                            SearchScreen(
                                query = query, state = state, recent = recent,
                                onQuery = search::setQuery, onClear = search::clearQuery, onSubmit = search::rememberQuery,
                                onToggleFavorites = search::toggleFavorites, onToggleMedia = search::toggleMedia,
                                onClearRecent = search::clearRecent, onOpen = { readerId = it },
                                contentPadding = padding,
                            )
                        }
                    }
                }
            }
        }
    }
    // Traducción (D-050): aviso con barra mientras se baja un idioma (fuera del lector, que tiene la suya).
    val translating by container.translation.running.collectAsStateWithLifecycle(null)
    translating?.takeIf { readerId == null }?.let { p ->
        com.d4vram.feedvault.ui.components.TranslationDownloadBanner(p, onCancel = { container.translation.cancel(p.pairs) }, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 88.dp))
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
    }

    // Al abrir: baja el modelo del idioma del móvil si falta (espera a una red sin límite de datos).
    // Después de las páginas de introducción pendientes (p. ej. la de traducir), no encima.
    if (invite == true && overlay == null && readerId == null) com.d4vram.feedvault.ui.components.TelegramInviteSheet(
        onOpen = { container.settings.telegramGroupOpened = true; context.openUrl(com.d4vram.feedvault.ui.components.TELEGRAM_GROUP) },
        onClose = { container.settings.countTelegramInvite(java.time.LocalDate.now().toEpochDay()); invite = false },
    )
    if (com.d4vram.feedvault.ui.components.releaseNotesDue(whatsNew, invite) && overlay == null) com.d4vram.feedvault.ui.components.WhatsNewDialog(BuildConfig.VERSION_NAME) {
        container.settings.notesSeenVersion = BuildConfig.VERSION_CODE
        whatsNew = false
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { container.translation.ensureDeviceModel() }
    // Al terminar una descarga, aviso: lista para usar o fallida. Solo cambios vistos con la app abierta.
    val translationReady = stringResource(R.string.translate_ready, "%s")
    val translationFailed = stringResource(R.string.translate_download_failed)
    val languageLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val seen = mutableMapOf<java.util.UUID, androidx.work.WorkInfo.State>()
        container.translation.downloads.collect { infos ->
            infos.forEach { info ->
                val before = seen.put(info.id, info.state)
                if (before == null || before.isFinished || !info.state.isFinished) return@forEach
                val pairs = com.d4vram.feedvault.translate.Languages.describe(container.translation.progressOf(info).pairs, languageLocale)
                when (info.state) {
                    androidx.work.WorkInfo.State.SUCCEEDED -> notify(translationReady.replace("%s", pairs), null)
                    androidx.work.WorkInfo.State.FAILED -> notify(translationFailed, null)
                    else -> Unit
                }
            }
        }
    }

    container.updater?.let { updater ->
        // Cada vuelta a primer plano; el propio updater limita a una consulta cada 6 h.
        androidx.lifecycle.compose.LifecycleResumeEffect(updater) {
            val job = scope.launch { updater.checkAndPrompt() }
            onPauseOrDispose { job.cancel() }
        }
        val prompt by updater.prompt.collectAsStateWithLifecycle()
        val updateState by updater.state.collectAsStateWithLifecycle()
        // Aviso de versión nueva: manda él; la invitación queda para otra apertura.
        androidx.compose.runtime.LaunchedEffect(prompt != null) { if (prompt != null) invite = false }
        prompt?.let { release ->
            com.d4vram.feedvault.ui.update.UpdateDialog(release, updateState, onUpdate = { updater.update(release) }, onLater = { updater.snooze(release) })
        }
    }

    organizing?.let { (postId, mode) ->
        OrganizeSheet(
            container, postId, mode,
            onDismiss = { organizing = null },
            onMoved = { name -> notify(movedTo.replace("%s", name ?: unsorted), null) },
        )
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    val cs = MaterialTheme.colorScheme
    NavigationBar(containerColor = cs.surfaceContainer) {
        listOf(
            Triple(Tab.LIBRARY, R.string.nav_library, R.drawable.ic_shelves to R.drawable.ic_shelves_fill),
            Triple(Tab.MAREA, R.string.nav_marea, R.drawable.ic_waves to R.drawable.ic_waves),
            Triple(Tab.SEARCH, R.string.nav_search, R.drawable.ic_search to R.drawable.ic_search),
        ).forEach { (tab, label, icons) ->
            val selected = tab == current
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = { FvIcon(if (selected) icons.second else icons.first, null) },
                label = { Text(stringResource(label), style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = cs.onSecondaryContainer, indicatorColor = cs.secondaryContainer,
                    selectedTextColor = cs.onSurface, unselectedIconColor = cs.onSurfaceVariant, unselectedTextColor = cs.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Abre la URL original en el navegador o en la app de la red. */
private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // Sin navegador: no hay nada razonable que hacer; el enlace sigue en el lector.
    }
}

/** Comparte el enlace original (no la copia: los medios guardados no salen del móvil). */
private fun Context.shareUrl(url: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    val chooser = Intent.createChooser(send, null)
        // Sin «Guardar en FeedVault» en la lista: ya está guardado.
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ShareActivity::class.java)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(chooser)
}
