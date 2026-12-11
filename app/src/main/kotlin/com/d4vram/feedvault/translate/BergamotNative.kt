package com.d4vram.feedvault.translate

/**
 * Funciones de libfeedvault_translate.so (src/main/cpp/bergamot_jni.cpp): slimt + zstd.
 * Errores del motor llegan como [IllegalStateException]. Solo se llama desde [Translation], que serializa las llamadas.
 */
internal object BergamotNative {
    init { System.loadLibrary("feedvault_translate") }

    /** Carga un modelo (mmap). [targetVocabulary] solo en los pares de dos vocabularios (chino, japonés, coreano). */
    external fun loadModel(model: String, vocabulary: String, targetVocabulary: String?, shortlist: String): Long
    external fun freeModel(handle: Long)
    /** Uno o dos modelos: con dos, slimt pivota (origen→inglés→destino) sin pasar el texto intermedio a Kotlin. */
    fun translate(models: LongArray, texts: List<String>): List<String> =
        translateUtf8(models, texts.map { it.toByteArray(Charsets.UTF_8) }.toTypedArray()).map { String(it, Charsets.UTF_8) }

    /** Texto como bytes UTF-8 de verdad (no el «UTF-8 modificado» de JNI, que rompe los emojis). */
    private external fun translateUtf8(models: LongArray, texts: Array<ByteArray>): Array<ByteArray>
    external fun decompressZstd(source: String, target: String)
}
