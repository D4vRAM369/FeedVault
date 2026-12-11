package com.d4vram.feedvault.save

import androidx.work.Data
import androidx.work.workDataOf

/**
 * Lo que hizo «Regenerar medios» en un post, para el aviso (chip) del lector. Viaja como salida del ExtractWorker.
 * [recovered]: medios bajados ahora. [kept]: los que ya estaban y no se tocaron. [missing]: los que siguen sin bajar.
 */
data class RegenReport(
    val textChanged: Boolean = false,
    val keptLongerText: Boolean = false,
    val recovered: Int = 0,
    val kept: Int = 0,
    val missing: Int = 0,
    val error: String? = null,
) {
    fun toData(): Data = workDataOf(
        K_TEXT to textChanged, K_LONGER to keptLongerText, K_RECOVERED to recovered, K_KEPT to kept, K_MISSING to missing,
        K_ERROR to error, K_REPORT to true,
    )

    companion object {
        private const val K_REPORT = "regen"
        private const val K_TEXT = "regenText"
        private const val K_LONGER = "regenLonger"
        private const val K_RECOVERED = "regenRecovered"
        private const val K_KEPT = "regenKept"
        private const val K_MISSING = "regenMissing"
        private const val K_ERROR = "regenError"

        fun from(data: Data): RegenReport? = if (!data.getBoolean(K_REPORT, false)) null else RegenReport(
            data.getBoolean(K_TEXT, false), data.getBoolean(K_LONGER, false), data.getInt(K_RECOVERED, 0),
            data.getInt(K_KEPT, 0), data.getInt(K_MISSING, 0), data.getString(K_ERROR),
        )
    }
}

/**
 * El texto que se guarda al volver a extraer: el nuevo (trae el formato y los saltos de línea al día), salvo que sea
 * un recorte del que ya había. Pasa con X: el CDN corta los tuits largos y la captura de x.com ya guardó el entero.
 */
internal fun regeneratedText(old: String?, new: String?): String? {
    if (new.isNullOrBlank()) return old
    if (old.isNullOrBlank()) return new
    val stem = new.trimEnd().trimEnd('…').trimEnd()
    return if (old.length > new.length && stem.isNotEmpty() && old.startsWith(stem)) old else new
}
