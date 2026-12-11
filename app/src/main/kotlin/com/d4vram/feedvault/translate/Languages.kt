package com.d4vram.feedvault.translate

import java.util.Locale

/** Par de modelos de Mozilla: de [from] a [to] (códigos de Firefox Translations: «es», «zh-Hans»…). */
data class LangPair(val from: String, val to: String) {
    val key get() = "$from-$to"
    override fun toString() = key

    companion object {
        fun parse(key: String): LangPair? = PIVOT.let { en ->
            // «zh-Hans-en» tiene guion dentro del código: uno de los dos lados siempre es inglés.
            when {
                key.startsWith("$en-") -> LangPair(en, key.removePrefix("$en-"))
                key.endsWith("-$en") -> LangPair(key.removeSuffix("-$en"), en)
                else -> null
            }
        }
    }
}

/** El inglés es el centro: Mozilla solo publica modelos desde y hacia inglés. */
const val PIVOT = "en"

/**
 * Lógica pura de idiomas (sin Android, con tests): qué modelos hacen falta para una traducción y a qué
 * idioma traducir según el móvil.
 */
object Languages {
    /**
     * Modelos necesarios para pasar de [from] a [to], en orden. Vacío si no hace falta traducir (mismo idioma).
     * Con [exists] = false para algún par, null: esa traducción no se puede hacer.
     * Directo si Mozilla tiene el par; si no, pivote por inglés (francés → inglés → español).
     */
    fun route(from: String, to: String, exists: (LangPair) -> Boolean): List<LangPair>? {
        if (from == to) return emptyList()
        val direct = LangPair(from, to)
        if (exists(direct)) return listOf(direct)
        if (from == PIVOT || to == PIVOT) return null
        val pivot = listOf(LangPair(from, PIVOT), LangPair(PIVOT, to))
        return pivot.takeIf { it.all(exists) }
    }

    /**
     * Código de Firefox Translations para un idioma de Android (BCP 47): «es-ES» → «es»,
     * «zh-TW» → «zh-Hant», «iw» → «he». Los que Mozilla nombra distinto se traducen aquí.
     */
    fun code(locale: Locale): String {
        val lang = locale.language
        return when (lang) {
            "zh" -> if (locale.script == "Hant" || (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO"))) "zh-Hant" else "zh-Hans"
            "iw" -> "he"
            "in" -> "id"
            "no" -> "nb"
            "fil" -> "tl"
            else -> lang
        }
    }

    /**
     * Idioma al que traducir: el primero de los idiomas del móvil (Ajustes → Idiomas, en orden) que tenga
     * modelo. Si ninguno lo tiene, null y el lector deja elegir.
     */
    fun target(deviceLocales: List<Locale>, supported: Set<String>): String? =
        deviceLocales.map(::code).firstOrNull { it in supported }

    /** Nombre del idioma en el idioma de la interfaz («francés», «chino (simplificado)»). */
    /**
     * Lo que se descarga, dicho como lo que se obtiene: del idioma del post al del móvil. «zh-Hans-en» con el
     * móvil en español → («zh-Hans», «es»), aunque por dentro pase por el inglés. Null si no hay pares.
     */
    fun endpoints(pairs: List<LangPair>, device: String): Pair<String, String>? {
        val first = pairs.firstOrNull() ?: return null
        val last = pairs.last().to
        return first.from to if (last == PIVOT && first.from != device) device else last
    }

    /** Idioma principal del sistema (al que traduce «Traducir»), en código de Mozilla. */
    fun device(): String = code(android.content.res.Resources.getSystem().configuration.locales[0])

    /** «Chino → Español» para avisos y diálogos de descarga. */
    fun describe(pairs: List<LangPair>, inLocale: Locale, device: String = device()): String =
        endpoints(pairs, device)?.let { (from, to) -> "${displayName(from, inLocale)} → ${displayName(to, inLocale)}" }.orEmpty()

    fun displayName(code: String, inLocale: Locale): String =
        Locale.forLanguageTag(code).getDisplayName(inLocale).replaceFirstChar { it.titlecase(inLocale) }
}
