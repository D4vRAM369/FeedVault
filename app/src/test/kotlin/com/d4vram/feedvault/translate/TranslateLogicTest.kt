package com.d4vram.feedvault.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

// Robolectric solo por org.json (en tests JVM puros es un stub).
@RunWith(RobolectricTestRunner::class)
class TranslateLogicTest {
    private val catalog = ModelCatalog.parse(javaClass.getResource("/fixtures/translate/records.json")!!.readText())
    private val mozilla = setOf("en-es", "es-en", "en-fr", "fr-en", "en-de", "de-en", "ja-en", "en-ja")
    private fun exists(p: LangPair) = p.key in mozilla

    @Test fun `route is direct, pivots through English or is not needed`() {
        assertEquals(listOf(LangPair("en", "es")), Languages.route("en", "es", ::exists))
        assertEquals(listOf(LangPair("fr", "en"), LangPair("en", "es")), Languages.route("fr", "es", ::exists))
        assertEquals(listOf(LangPair("ja", "en"), LangPair("en", "de")), Languages.route("ja", "de", ::exists))
        assertEquals(emptyList<LangPair>(), Languages.route("es", "es", ::exists))
        assertNull(Languages.route("sw", "es", ::exists)) // sin modelo
        assertNull(Languages.route("en", "sw", ::exists))
    }

    @Test fun `device locale maps to Mozilla codes`() {
        assertEquals("es", Languages.code(Locale.forLanguageTag("es-ES")))
        assertEquals("zh-Hant", Languages.code(Locale.forLanguageTag("zh-TW")))
        assertEquals("zh-Hant", Languages.code(Locale.forLanguageTag("zh-Hant-CN")))
        assertEquals("zh-Hans", Languages.code(Locale.forLanguageTag("zh-CN")))
        assertEquals("he", Languages.code(Locale.forLanguageTag("iw-IL")))
        assertEquals("nb", Languages.code(Locale.forLanguageTag("no")))
        assertEquals("tl", Languages.code(Locale.forLanguageTag("fil-PH")))
    }

    @Test fun `target is the first device language with a model`() {
        val supported = setOf("en", "es", "fr")
        assertEquals("fr", Languages.target(listOf(Locale.forLanguageTag("sw"), Locale.forLanguageTag("fr-BE"), Locale.ENGLISH), supported))
        assertNull(Languages.target(listOf(Locale.forLanguageTag("sw")), supported))
    }

    @Test fun `pair keys with a hyphenated code`() {
        assertEquals(LangPair("zh-Hans", "en"), LangPair.parse("zh-Hans-en"))
        assertEquals(LangPair("en", "zh-Hant"), LangPair.parse("en-zh-Hant"))
        assertEquals(LangPair("en", "es"), LangPair.parse(LangPair("en", "es").key))
    }

    @Test fun `catalog keeps the Android build and the newest release`() {
        assertEquals(setOf("en-es", "ko-en", "az-en", "en-ja"), catalog.keys.map { it.key }.toSet())
        val ko = catalog.getValue(LangPair("ko", "en"))
        assertEquals("3.1", ko.version) // la de Android, no la de escritorio
        assertEquals(31458175L, ko.files.single { it.type == "model" }.size)
        assertEquals("3.1", catalog.getValue(LangPair("az", "en")).version) // la alfa de Nightly, fuera
        val es = catalog.getValue(LangPair("en", "es"))
        assertEquals(setOf("model", "vocab", "lex"), es.files.map { it.type }.toSet())
        assertEquals(22085725L + 348996 + 1687731, es.downloadBytes)
        assertTrue(es.files.all { it.url.startsWith(ModelCatalog.ATTACHMENTS_URL + "main-workspace/") })
        assertEquals(setOf("model", "lex", "srcvocab", "trgvocab"), catalog.getValue(LangPair("en", "ja")).files.map { it.type }.toSet())
    }

    @Test fun `versions compare like Firefox`() {
        assertTrue(ModelCatalog.compareVersions("3.1", "3.0") > 0)
        assertTrue(ModelCatalog.compareVersions("3.0", "3.0a1") > 0)
        assertTrue(ModelCatalog.compareVersions("10.0", "9.2") > 0)
        assertEquals(0, ModelCatalog.compareVersions("3.0", "3.0"))
    }

    @Test fun `guesses the language`() {
        assertEquals("en", LanguageGuess.guess("I saved this because the thread is great and you should read it"))
        assertEquals("es", LanguageGuess.guess("Lo guardé porque el hilo es muy bueno y explica todo"))
        assertEquals("fr", LanguageGuess.guess("C'est un très bon fil, je vous le recommande pour les vacances"))
        assertEquals("de", LanguageGuess.guess("Das ist ein sehr guter Beitrag und ich finde ihn nicht schlecht"))
        assertEquals("pt", LanguageGuess.guess("Não sei se você viu, mas este fio é muito bom"))
        assertEquals("ja", LanguageGuess.guess("今日はとても良い天気です"))
        assertEquals("ko", LanguageGuess.guess("오늘은 날씨가 좋네요"))
        assertEquals("zh-Hans", LanguageGuess.guess("这个说法很有意思，我们来看看"))
        assertEquals("zh-Hant", LanguageGuess.guess("這個說法很有意思，我們來看看"))
        assertEquals("ru", LanguageGuess.guess("Это очень интересно, и я не знаю что сказать"))
        assertEquals("uk", LanguageGuess.guess("Це дуже цікаво, і я не знаю що сказати"))
        assertEquals("ar", LanguageGuess.guess("هذا الموضوع في غاية الأهمية على ما أظن"))
        assertNull(LanguageGuess.guess("12345 !!! 🙂"))
    }

    @Test fun `markdown segments keep the structure and skip code`() {
        val md = "## Título\n\nUn **párrafo** con [enlace](https://example.com).\n\n- uno\n- dos\n\n1. primero\n\n> cita\n\n```\nval x = 1\n```"
        assertEquals(listOf("Título", "Un párrafo con enlace.", "uno", "dos", "primero", "cita"), MarkdownSegments.texts(md))
        assertEquals(
            "## Title\n\nA paragraph with a link.\n\n- one\n\n- two\n\n1. first\n\n> quote\n\n```\nval x = 1\n```",
            MarkdownSegments.rebuild(md, listOf("Title", "A paragraph with a link.", "one", "two", "first", "quote")),
        )
    }

    @Test
    fun download_is_described_from_post_language_to_device_language() {
        fun ends(keys: String, device: String) = Languages.endpoints(keys.split(",").map { LangPair.parse(it)!! }, device)
        assertEquals("zh-Hans" to "es", ends("zh-Hans-en", "es"))          // falta solo chino → inglés: se obtiene chino → español
        assertEquals("zh-Hans" to "es", ends("zh-Hans-en,en-es", "es"))
        assertEquals("en" to "es", ends("en-es", "es"))                   // la descarga automática
        assertEquals("fr" to "en", ends("fr-en", "en"))                   // móvil en inglés
        assertEquals(null, Languages.endpoints(emptyList(), "es"))
    }

    @Test
    fun downloads_missing_or_newer_models_only() {
        val root = kotlin.io.path.createTempDirectory("models").toFile()
        fun install(key: String, version: String?) = java.io.File(root, key).apply {
            mkdirs(); java.io.File(this, "ready").writeText("model\tm.bin"); version?.let { java.io.File(this, "version").writeText(it) }
        }
        install("en-es", "3.0")
        install("en-fr", null)                        // bajado antes de guardar versiones: no se ofrece actualizar
        java.io.File(root, "en-de.new").apply { mkdirs(); java.io.File(this, "ready").writeText("") } // a medias
        java.io.File(root, "catalog.json").writeText("""{"data":[]}""") // reciente: no sale a la red
        val store = ModelStore(root, okhttp3.OkHttpClient(), "test")
        assertEquals(emptySet<LangPair>(), store.installed.value)  // al crearse no toca el disco (hilo principal)
        kotlinx.coroutines.runBlocking { store.catalog() }          // la primera lectura, ya en IO
        fun entry(key: String, version: String) = ModelEntry(LangPair.parse(key)!!, version, emptyList())
        assertEquals(setOf(LangPair("en", "es"), LangPair("en", "fr")), store.installed.value) // ignora la carpeta .new
        assertTrue(store.needsDownload(entry("en-es", "3.1")))   // versión nueva
        assertTrue(!store.needsDownload(entry("en-es", "3.0")))  // al día
        assertTrue(!store.needsDownload(entry("en-fr", "9.0")))  // versión desconocida
        assertTrue(store.needsDownload(entry("en-it", "1.0")))   // no instalado
        root.deleteRecursively()
    }
}
