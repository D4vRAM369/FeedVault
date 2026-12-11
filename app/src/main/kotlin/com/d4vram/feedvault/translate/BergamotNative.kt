package com.d4vram.feedvault.translate

/**
 * Funciones de libfeedvault_translate.so (src/main/cpp/bergamot_jni.cpp): slimt + zstd.
 * Errores del motor llegan como [IllegalStateException]. Solo se llama desde [Translator], que serializa las llamadas.
 */
internal object BergamotNative {
    init { System.loadLibrary("feedvault_translate") }

    /** Carga un modelo (mmap). [targetVocabulary] solo en los pares de dos vocabularios (chino, japonés, coreano). */
    external fun loadModel(model: String, vocabulary: String, targetVocabulary: String?, shortlist: String): Long
    external fun freeModel(handle: Long)
    /** Uno o dos modelos: con dos, slimt pivota (origen→inglés→destino) sin pasar el texto intermedio a Kotlin. */
    external fun translate(models: LongArray, texts: Array<String>): Array<String>
    external fun decompressZstd(source: String, target: String)
}
