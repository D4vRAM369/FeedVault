package com.d4vram.feedvault.translate

import org.json.JSONObject

/** Un archivo de un modelo: [url] en la CDN de Mozilla, comprimido con zstd; los hashes son SHA-256. */
data class ModelFile(
    val type: String, // model, lex, vocab, srcvocab, trgvocab
    val name: String, // nombre ya descomprimido: model.enes.intgemm.alphas.bin
    val url: String,
    val size: Long, // bytes a descargar (comprimido)
    val hash: String, // del .zst
    val decompressedHash: String,
)

data class ModelEntry(val pair: LangPair, val version: String, val files: List<ModelFile>) {
    val downloadBytes get() = files.sumOf { it.size }
}

/**
 * Catálogo de modelos de Firefox Translations (Remote Settings de Mozilla, colección translations-models-v2):
 * el mismo sitio del que los baja Firefox. Kotlin puro para poder probarlo con un JSON guardado.
 */
object ModelCatalog {
    const val RECORDS_URL = "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/translations-models-v2/records"
    const val ATTACHMENTS_URL = "https://firefox-settings-attachments.cdn.mozilla.net/"

    /**
     * Un modelo por par. Reglas de Firefox:
     * - Sin filtro, o con filtro «solo Android» (más ligeros: coreano, japonés, ruso, chino): sí.
     * - «No Android» o solo para Nightly (versiones alfa): no.
     * - Varias versiones válidas: la más alta, y todos los archivos de esa versión.
     * Un par sin modelo, vocabulario y lista léxica completos se descarta.
     */
    fun parse(json: String): Map<LangPair, ModelEntry> {
        val data = JSONObject(json).getJSONArray("data")
        val records = (0 until data.length()).map { data.getJSONObject(it) }.filter { usable(it.optString("filter_expression")) }
        return records.groupBy { LangPair(it.getString("sourceLanguage"), it.getString("targetLanguage")) }
            .mapNotNull { (pair, list) ->
                val version = list.map { it.getString("version") }.maxWithOrNull(::compareVersions) ?: return@mapNotNull null
                val files = list.filter { it.getString("version") == version }.map { r ->
                    val a = r.getJSONObject("attachment")
                    ModelFile(
                        type = r.getString("fileType"), name = r.getString("name"),
                        url = ATTACHMENTS_URL + a.getString("location"), size = a.getLong("size"),
                        hash = a.getString("hash"), decompressedHash = r.getString("decompressedHash"),
                    )
                }
                val types = files.map { it.type }.toSet()
                val complete = "model" in types && "lex" in types && ("vocab" in types || ("srcvocab" in types && "trgvocab" in types))
                if (complete) pair to ModelEntry(pair, version, files) else null
            }.toMap()
    }

    private fun usable(filter: String) = filter.isBlank() || filter.replace(" ", "") == "env.appinfo.OS=='Android'"

    /** «3.1» > «3.0» > «3.0a1» (alfa: antes que la versión sin letra). */
    internal fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = Regex("""\d+|[a-z]+""").findAll(v).map { it.value }.toList()
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i)
            val y = pb.getOrNull(i)
            when {
                x == y -> continue
                x == null -> return if (y!!.first().isLetter()) 1 else -1 // 3.0 > 3.0a1
                y == null -> return if (x.first().isLetter()) -1 else 1
                x.first().isDigit() && y.first().isDigit() -> return x.toInt().compareTo(y.toInt())
                else -> return x.compareTo(y)
            }
        }
        return 0
    }
}
