package com.d4vram.feedvault.save

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/** Categoría tal como viaja: por nombre (los ids no significan nada en otro móvil). Sin color → el de por defecto al importar. */
data class TransferCategory(val name: String, val colorArgb: Int?, val icon: String?)

/** Un post tal como viaja: lo que se puede volver a descargar (la URL) y lo que puso el usuario (categoría, etiquetas, nota…). */
data class TransferPost(
    val url: String,
    val network: String?,
    val title: String?,
    val text: String?,
    val author: String?,
    val handle: String?,
    val publishedAt: Long?,
    val savedAt: Long?,
    val category: String?,
    val tags: List<String>,
    val favorite: Boolean,
    val note: String?,
    val flair: String?,
)

/** El contenido de un .json o .csv de FeedVault. [skipped]: filas leídas sin URL (solo al leer CSV). */
data class TransferFile(
    val categories: List<TransferCategory>,
    val posts: List<TransferPost>,
    val createdAt: Long,
    val skipped: Int = 0,
)

/**
 * Formato de intercambio: JSON (todo) y CSV (para hojas de cálculo y otras apps). Lógica pura, sin base de datos.
 * Sin medios: quien importa los vuelve a descargar de la red.
 */
object TransferFormat {
    private const val APP = "FeedVault"
    private const val KIND = "transfer"
    private const val FORMAT = 1
    private const val BOM = '\uFEFF'
    val CSV_HEADER = listOf("url", "network", "title", "text", "author", "handle", "published_at", "saved_at", "category", "category_color", "tags", "favorite", "note")

    /** Detecta el formato por el primer carácter útil: `{` → JSON; si no, CSV. */
    fun read(bytes: ByteArray): TransferFile {
        val text = bytes.toString(Charsets.UTF_8).trimStart(BOM, ' ', '\n', '\r', '\t')
        return if (text.startsWith("{")) fromJson(text) else fromCsv(text)
    }

    // ---------- JSON ----------

    fun toJson(file: TransferFile, appVersion: String): String = JSONObject()
        .put("app", APP).put("kind", KIND).put("format", FORMAT).put("createdAt", file.createdAt).put("appVersion", appVersion)
        .put("categories", JSONArray(file.categories.map { c -> JSONObject().put("name", c.name).put("color", c.colorArgb ?: JSONObject.NULL).put("icon", c.icon ?: JSONObject.NULL) }))
        .put(
            "posts",
            JSONArray(
                file.posts.map { p ->
                    JSONObject().put("url", p.url).put("network", p.network.orNull()).put("title", p.title.orNull()).put("text", p.text.orNull())
                        .put("author", p.author.orNull()).put("handle", p.handle.orNull()).put("publishedAt", p.publishedAt ?: JSONObject.NULL)
                        .put("savedAt", p.savedAt ?: JSONObject.NULL).put("category", p.category.orNull()).put("tags", JSONArray(p.tags))
                        .put("favorite", p.favorite).put("note", p.note.orNull()).put("flair", p.flair.orNull())
                },
            ),
        )
        .toString(2)

    fun fromJson(text: String): TransferFile {
        val root = try { JSONObject(text.trimStart(BOM)) } catch (e: Exception) { throw BackupException("Not a FeedVault file") }
        if (root.optString("app") != APP || root.optString("kind") != KIND) throw BackupException("Not a FeedVault file")
        if (root.optInt("format") > FORMAT) throw BackupException("File from a newer version")
        val categories = root.optJSONArray("categories").objects().map { c ->
            TransferCategory(c.getString("name"), c.longOrNull("color")?.toInt(), c.stringOrNull("icon"))
        }
        val posts = root.optJSONArray("posts").objects().mapNotNull { p ->
            val url = p.stringOrNull("url")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TransferPost(
                url = url, network = p.stringOrNull("network"), title = p.stringOrNull("title"), text = p.stringOrNull("text"),
                author = p.stringOrNull("author"), handle = p.stringOrNull("handle"), publishedAt = p.longOrNull("publishedAt"),
                savedAt = p.longOrNull("savedAt"), category = p.stringOrNull("category"),
                tags = p.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                favorite = p.optBoolean("favorite"), note = p.stringOrNull("note"), flair = p.stringOrNull("flair"),
            )
        }
        return TransferFile(categories, posts, root.optLong("createdAt"))
    }

    private fun String?.orNull(): Any = this ?: JSONObject.NULL
    private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else optString(key)
    private fun JSONObject.longOrNull(key: String) = if (isNull(key)) null else optLong(key)
    private fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()

    // ---------- CSV (RFC 4180) ----------

    /** UTF-8 con BOM (Excel lo abre con tildes bien), separador «,», CRLF, fechas ISO-8601, etiquetas con «;». */
    fun toCsv(file: TransferFile): String {
        val colors = file.categories.associate { it.name to it.colorArgb }
        val sb = StringBuilder().append(BOM).append(CSV_HEADER.joinToString(",")).append("\r\n")
        for (p in file.posts) {
            val row = listOf(
                p.url, p.network, p.title, p.text, p.author, p.handle, p.publishedAt?.let(::iso), p.savedAt?.let(::iso),
                p.category, p.category?.let(colors::get)?.let { "#%08X".format(it) }, p.tags.joinToString(";"),
                p.favorite.toString(), p.note,
            )
            row.joinTo(sb, ",") { csvField(it.orEmpty()) }
            sb.append("\r\n")
        }
        return sb.toString()
    }

    /**
     * Lee un CSV de FeedVault o hecho a mano / por otra app: solo hace falta una columna `url` (sin importar
     * mayúsculas ni orden). Separador «,» o «;» (Excel en español), según cuál aparezca más en la cabecera.
     */
    fun fromCsv(text: String): TransferFile {
        val body = text.trimStart(BOM)
        val headerLine = body.lineSequence().firstOrNull().orEmpty()
        val delimiter = if (headerLine.count { it == ';' } > headerLine.count { it == ',' }) ';' else ','
        val rows = parseCsv(body, delimiter).filterNot { r -> r.all { it.isBlank() } }
        val header = rows.firstOrNull()?.map { it.trim().lowercase(java.util.Locale.ROOT) } ?: throw BackupException("Empty file")
        val col = header.withIndex().associate { (i, name) -> name to i }
        val urlCol = col["url"] ?: throw BackupException("No url column")
        fun List<String>.get(name: String) = col[name]?.let { getOrNull(it) }?.let(::unescapeFormula)?.trim()?.takeIf { it.isNotEmpty() }

        val categories = LinkedHashMap<String, TransferCategory>()
        var skipped = 0
        val posts = rows.drop(1).mapNotNull { r ->
            val url = r.getOrNull(urlCol)?.trim()?.takeIf { it.isNotEmpty() } ?: run { skipped++; return@mapNotNull null }
            val category = r.get("category")
            if (category != null && category !in categories) categories[category] = TransferCategory(category, r.get("category_color")?.let(::parseColor), null)
            TransferPost(
                url = url, network = r.get("network"), title = r.get("title"), text = r.get("text"), author = r.get("author"),
                handle = r.get("handle"), publishedAt = r.get("published_at")?.let(::parseDate), savedAt = r.get("saved_at")?.let(::parseDate),
                category = category, tags = r.get("tags")?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                favorite = r.get("favorite")?.lowercase(java.util.Locale.ROOT) in setOf("true", "1", "yes", "sí", "si", "x", "verdadero"), // «VERDADERO»: Excel en español
                note = r.get("note"), flair = null,
            )
        }
        return TransferFile(categories.values.toList(), posts, System.currentTimeMillis(), skipped)
    }

    /**
     * Inyección de fórmulas: el texto de un post es de terceros, y en Excel/Sheets una celda que empieza por
     * `= + - @` (o tabulador) se ejecuta como fórmula. Se le antepone `'` (Excel lo muestra como texto) y al leer se quita.
     */
    private fun isFormulaStart(c: Char?) = c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r'

    private fun csvField(raw: String): String {
        val value = if (isFormulaStart(raw.firstOrNull())) "'$raw" else raw
        return if (value.any { it == ',' || it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    private fun unescapeFormula(value: String) = if (value.startsWith("'") && isFormulaStart(value.getOrNull(1))) value.substring(1) else value

    /** Analizador por estados: dentro de comillas, comas y saltos de línea son texto; `""` es una comilla. */
    internal fun parseCsv(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> field.append(c)
                c == '"' && field.isEmpty() -> quoted = true
                c == delimiter -> { row.add(field.toString()); field.clear() }
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit // el \n de después cierra la fila
                c == '\n' || c == '\r' -> { row.add(field.toString()); field.clear(); rows.add(row); row = mutableListOf() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }

    private fun iso(millis: Long) = Instant.ofEpochMilli(millis).toString()

    /** ISO-8601 o milisegundos; otra cosa → null (una fecha rara no tira la fila). */
    private fun parseDate(value: String): Long? =
        value.toLongOrNull() ?: runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

    /** `#AARRGGBB` o `#RRGGBB` (opaco). */
    private fun parseColor(value: String): Int? {
        val hex = value.removePrefix("#")
        return when (hex.length) {
            8 -> hex.toLongOrNull(16)?.toInt()
            6 -> hex.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
            else -> null
        }
    }
}
