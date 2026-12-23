package com.d4vram.feedvault.save

import android.database.sqlite.SQLiteDatabase
import com.d4vram.feedvault.data.FeedVaultDatabase
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Copia lista para importar: ya descomprimida y comprobada, a falta de que el usuario confirme. */
data class PreparedBackup(val dir: File, val posts: Int, val createdAt: Long)

open class BackupException(message: String) : Exception(message)

/**
 * Copia de seguridad en un ZIP: `manifest.json`, la base de datos (`feedvault.db`) y los medios (`media/…`).
 * Se copia el archivo de SQLite tal cual (no un JSON): conserva todo, y una copia de una versión
 * anterior del esquema se actualiza sola con las migraciones de Room al abrirla.
 * Importar REEMPLAZA el archivo entero; después hay que reiniciar la app ([apply] no lo hace).
 */
class Backup(
    private val db: FeedVaultDatabase,
    private val dbFile: File,
    private val mediaRoot: File,
    private val workDir: File,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [onProgress] (bytes copiados, total): tras la base de datos y tras cada medio, para la notificación ([BackupNotice]). */
    suspend fun export(out: OutputStream, onProgress: (Long, Long) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        val sqlite = db.openHelper.writableDatabase
        // La lista de medios se hace antes de empezar, para saber el total. ponytail: el tamaño de la base de datos
        // se mide antes del checkpoint; si crece un poco, el progreso se recorta al 100 %.
        val files = mediaRoot.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") }.toList()
        val total = dbFile.length() + files.sumOf { it.length() }
        var done = 0L
        fun advance(bytes: Long) {
            done = (done + bytes).coerceAtMost(total)
            onProgress(done, total)
        }
        ZipOutputStream(out.buffered()).use { zip ->
            zip.entry(MANIFEST) {
                JSONObject().put("app", APP).put("format", FORMAT).put("schemaVersion", sqlite.version)
                    .put("appVersion", appVersion).put("createdAt", now()).toString(2).toByteArray().let(it::write)
            }
            // Todo lo del WAL al archivo principal y, con la escritura bloqueada, se copia ese archivo.
            // Si algo se guardó entre el checkpoint y el bloqueo, el WAL ya no está vacío: se repite.
            val wal = File(dbFile.path + "-wal")
            for (attempt in 1..5) {
                sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
                sqlite.beginTransaction()
                try {
                    if (wal.length() > 0L && attempt < 5) continue
                    if (wal.length() > 0L) throw BackupException("Database busy")
                    zip.entry(DB) { dbFile.inputStream().use { input -> input.copyTo(it) } }
                    advance(dbFile.length())
                    break
                } finally {
                    sqlite.endTransaction()
                }
            }
            // Fotos y vídeos ya van comprimidos: sin deflate, mucho más rápido y apenas más grande.
            zip.setLevel(Deflater.NO_COMPRESSION)
            files.forEach { file ->
                zip.entry("$MEDIA/${file.relativeTo(mediaRoot).invariantSeparatorsPath}") { file.inputStream().use { input -> input.copyTo(it) } }
                advance(file.length())
            }
            if (done < total) onProgress(total, total) // un medio borrado mientras tanto: se acaba igual al 100 %
        }
    }

    /**
     * Igual que [export], pero cifrado con contraseña (.fvault, [VaultCrypto]). En streaming: no hace falta
     * espacio libre para una segunda copia sin cifrar. Cerrar el ZIP cierra el cifrado, que escribe el último bloque.
     */
    suspend fun exportEncrypted(out: OutputStream, password: CharArray, onProgress: (Long, Long) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        export(VaultCrypto.encrypting(out, password), onProgress)
    }

    /** Descifra al vuelo y sigue como [prepare]. Contraseña mala → [WrongPasswordException], sin dejar temporales. */
    suspend fun prepareEncrypted(input: InputStream, password: CharArray): PreparedBackup = withContext(Dispatchers.IO) {
        prepare(VaultCrypto.decrypting(input.buffered(), password))
    }

    /** Descomprime en una carpeta temporal y comprueba manifest y base de datos, sin tocar nada del archivo actual. */
    suspend fun prepare(input: InputStream): PreparedBackup = withContext(Dispatchers.IO) {
        val dir = File(workDir, "import").apply { deleteRecursively(); mkdirs() }
        try {
            ZipInputStream(input.buffered()).use { zip ->
                generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                    val target = File(dir, entry.name)
                    // Zip slip: un nombre como «../../databases/x» no puede escribir fuera de la carpeta.
                    if (!target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) throw BackupException("Bad entry ${entry.name}")
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val manifest = File(dir, MANIFEST).takeIf { it.exists() }?.readText()?.let(::JSONObject) ?: throw BackupException("No manifest")
            if (manifest.optString("app") != APP || manifest.optInt("format") != FORMAT) throw BackupException("Not a FeedVault backup")
            val current = db.openHelper.readableDatabase.version
            if (manifest.optInt("schemaVersion") > current) throw BackupException("Backup from a newer version")
            // Lectura y escritura: el integrity_check de FTS4 escribe. Es la copia temporal, no el archivo del usuario.
            val posts = SQLiteDatabase.openDatabase(File(dir, DB).path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
                copy.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); val r = it.getString(0); if (r != "ok") throw BackupException("Damaged database: $r") }
                copy.rawQuery("SELECT COUNT(*) FROM Post", null).use { it.moveToFirst(); it.getInt(0) }
            }
            PreparedBackup(dir, posts, manifest.optLong("createdAt"))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e as? BackupException ?: BackupException(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Sustituye base de datos y medios por los de la copia. Cierra Room: la app hay que reiniciarla justo después.
     * Lo nuevo se deja listo al lado antes de borrar nada, y se cambia con renombrados (misma partición: instantáneo).
     */
    suspend fun apply(prepared: PreparedBackup) = withContext(Dispatchers.IO) {
        val newDb = File(dbFile.path + ".new").also { File(prepared.dir, DB).copyTo(it, overwrite = true) }
        val newMedia = File(prepared.dir, MEDIA).apply { mkdirs() }
        val oldMedia = File(mediaRoot.path + ".old").apply { deleteRecursively() }
        db.close()
        listOf("-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        if (!newDb.renameTo(dbFile)) throw BackupException("Could not replace database")
        if (mediaRoot.exists() && !mediaRoot.renameTo(oldMedia)) throw BackupException("Could not move media")
        if (!newMedia.renameTo(mediaRoot)) newMedia.copyRecursively(mediaRoot, overwrite = true)
        oldMedia.deleteRecursively()
        prepared.dir.deleteRecursively()
    }

    private inline fun ZipOutputStream.entry(name: String, write: (OutputStream) -> Unit) {
        putNextEntry(ZipEntry(name))
        write(this)
        closeEntry()
    }

    companion object {
        private const val APP = "FeedVault"
        private const val FORMAT = 1
        private const val MANIFEST = "manifest.json"
        private const val DB = "feedvault.db"
        private const val MEDIA = "media"
    }
}
