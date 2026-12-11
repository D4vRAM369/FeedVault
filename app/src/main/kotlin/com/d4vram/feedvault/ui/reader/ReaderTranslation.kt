package com.d4vram.feedvault.ui.reader

import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.translate.LangPair
import com.d4vram.feedvault.translate.LanguageGuess
import com.d4vram.feedvault.translate.Translation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TranslateProblem { OFFLINE, NO_MODEL, SAME_LANGUAGE, DOWNLOAD_FAILED, FAILED }
enum class LanguageSide { SOURCE, TARGET }

/**
 * Estado del «Traducir» del lector. La traducción vive solo en memoria (con el lector abierto): nada
 * se guarda en Room (la v5 está congelada) ni en disco.
 */
data class TranslateState(
    val from: String? = null,
    val to: String? = null,
    val translated: String? = null,
    val showing: Boolean = false,
    val busy: Boolean = false,
    val downloading: Boolean = false,
    /** Los que se están bajando por este post (para «Cancelar»). */
    val downloadingPairs: List<LangPair> = emptyList(),
    /** Diálogo «Descargar N MB»: faltan [offer] para traducir. */
    val offer: List<LangPair>? = null,
    val offerBytes: Long = 0,
    val problem: TranslateProblem? = null,
    /** Lista de idiomas abierta para elegir origen o destino. */
    val picking: LanguageSide? = null,
    val languages: List<String> = emptyList(),
)

class ReaderTranslation(private val translation: Translation, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(TranslateState())
    val state: StateFlow<TranslateState> = _state
    val progress = translation.running
    private var text: String = ""
    private var translatedKey: Triple<String, String, String>? = null
    private var cancelled = false

    /** «Traducir»: al idioma del móvil, desde el idioma detectado (los dos se pueden cambiar). */
    fun translate(markdown: String) = scope.launch {
        text = markdown
        val s = _state.value
        val to = s.to ?: translation.deviceTarget()
        if (to == null) {
            // Sin catálogo (nunca hubo red) o el idioma del móvil no tiene modelo: que elija.
            val langs = translation.languages()
            _state.update { it.copy(problem = if (langs == null) TranslateProblem.OFFLINE else null, picking = langs?.let { LanguageSide.TARGET }, languages = langs.orEmpty().sorted()) }
            return@launch
        }
        val from = s.from ?: LanguageGuess.guess(Markdown.plain(markdown))
        if (from == null) {
            _state.update { it.copy(to = to, picking = LanguageSide.SOURCE, languages = translation.languages().orEmpty().sorted()) }
            return@launch
        }
        _state.update { it.copy(from = from, to = to, problem = null) }
        if (translatedKey == Triple(markdown, from, to)) { _state.update { it.copy(showing = true) }; return@launch }
        if (from == to) { _state.update { it.copy(problem = TranslateProblem.SAME_LANGUAGE) }; return@launch }
        val route = translation.route(from, to)
        if (route == null) {
            _state.update { it.copy(problem = if (translation.languages() == null) TranslateProblem.OFFLINE else TranslateProblem.NO_MODEL) }
            return@launch
        }
        val missing = route.filter { it !in translation.store.installed.value }
        if (missing.isNotEmpty()) {
            _state.update { it.copy(offer = missing, offerBytes = translation.missingBytes(missing)) }
            return@launch
        }
        run(route, from, to)
    }

    /** «Descargar» en el diálogo: baja lo que falta y traduce al terminar. */
    fun acceptDownload() = scope.launch {
        val missing = _state.value.offer ?: return@launch
        cancelled = false
        _state.update { it.copy(offer = null, downloading = true, downloadingPairs = missing) }
        translation.download(missing)
        // Espera a que estén todos o a que la cola de descargas acabe sin ellos (falló). La primera lista
        // de WorkManager puede ser de antes del encolado: solo cuenta «acabó» tras ver algo pendiente.
        var seenPending = false
        val ok = combine(translation.downloads, translation.store.installed) { infos, installed ->
            if (infos.any { !it.state.isFinished }) seenPending = true
            when {
                installed.containsAll(missing) -> true
                seenPending && infos.none { !it.state.isFinished } -> false
                else -> null
            }
        }.first { it != null }!!
        _state.update { it.copy(downloading = false, downloadingPairs = emptyList(), problem = if (ok || cancelled) null else TranslateProblem.DOWNLOAD_FAILED) }
        if (ok) translate(text)
    }

    /**
     * El texto del post cambió (Regenerar): si se estaba viendo traducido, se traduce el nuevo; si no, la
     * traducción vieja se tira para que «Ver traducción» no enseñe la del texto anterior.
     */
    fun textChanged(markdown: String) {
        if (text.isEmpty() || markdown == text) return
        translatedKey = null
        val wasShowing = _state.value.showing
        _state.update { it.copy(translated = null, showing = false) }
        if (wasShowing) translate(markdown) else text = markdown
    }

    /** «Cancelar» mientras baja lo que faltaba: sin aviso de error (lo pidió el usuario). */
    fun cancelDownload() {
        cancelled = true
        translation.cancel(_state.value.downloadingPairs)
    }

    fun dismissOffer() = _state.update { it.copy(offer = null) }
    fun showOriginal() = _state.update { it.copy(showing = false) }
    fun dismissProblem() = _state.update { it.copy(problem = null) }

    fun pick(side: LanguageSide) = scope.launch {
        _state.update { it.copy(picking = side, languages = translation.languages().orEmpty().sorted()) }
    }

    fun dismissPicker() = _state.update { it.copy(picking = null) }

    /** Idioma elegido en la lista: se traduce otra vez con él. */
    fun choose(code: String) {
        val side = _state.value.picking ?: return
        _state.update { if (side == LanguageSide.SOURCE) it.copy(from = code, picking = null) else it.copy(to = code, picking = null) }
        translate(text)
    }

    private suspend fun run(route: List<LangPair>, from: String, to: String) {
        _state.update { it.copy(busy = true) }
        val result = runCatching { translation.translate(text, route) }
        result.onSuccess { translatedKey = Triple(text, from, to) }
        _state.update {
            it.copy(busy = false, translated = result.getOrNull() ?: it.translated, showing = result.isSuccess, problem = if (result.isFailure) TranslateProblem.FAILED else null)
        }
    }
}
