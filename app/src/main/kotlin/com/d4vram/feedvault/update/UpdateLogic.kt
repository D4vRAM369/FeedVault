package com.d4vram.feedvault.update

/** Una release de GitHub ya elegida para este móvil: el APK que toca y lo que hace falta para verificarlo. */
data class Release(
    val version: String,
    val changelog: String,
    val apkName: String,
    val url: String,
    val size: Long,
    val sha256: String,
)

/** La parte del actualizador que no toca el móvil ni la red: se prueba con tests de JVM. */
object UpdateLogic {
    private val NUMERIC = Regex("""^\d+(\.\d+)*$""")

    /** true si [remote] (tag, con o sin `v`) es mayor que [current]. Tags raros o con sufijo (`-rc1`) → false. */
    fun isNewer(remote: String, current: String): Boolean {
        val r = remote.removePrefix("v").takeIf { NUMERIC.matches(it) } ?: return false
        val c = current.removePrefix("v").takeIf { NUMERIC.matches(it) } ?: return false
        val a = r.split('.').map { it.toInt() }
        val b = c.split('.').map { it.toInt() }
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** APK arm64 si el móvil lo admite y existe; si no, el universal; sin ninguno, null. */
    fun pickApk(names: List<String>, version: String, abis: List<String>): String? {
        val small = "FeedVault-$version.apk"
        val universal = "FeedVault-$version-universal.apk"
        return if ("arm64-v8a" in abis && small in names) small else universal.takeIf { it in names }
    }

    /** Las notas son bilingües (`### English` … `---` … `### Español`): devuelve solo la del idioma. Sin secciones, todo. */
    fun changelogSection(body: String, spanish: Boolean): String {
        val header = if (spanish) "### Español" else "### English"
        val block = body.replace("\r\n", "\n").split(Regex("""\n-{3,}\n""")).firstOrNull { header in it } ?: return body.trim()
        return block.lineSequence()
            .filterNot { it.trim() == header || it.startsWith("## ") }
            .joinToString("\n").trim()
    }

    /** JSON de `releases/latest` → [Release] para estas [abis], o null si es borrador, prerelease o falta APK o hash. */
    fun parseRelease(json: String, abis: List<String>, spanish: Boolean): Release? {
        val o = org.json.JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val version = o.optString("tag_name").removePrefix("v").ifEmpty { return null }
        val assets = o.optJSONArray("assets") ?: return null
        val byName = (0 until assets.length()).map { assets.getJSONObject(it) }.associateBy { it.optString("name") }
        val name = pickApk(byName.keys.toList(), version, abis) ?: return null
        val asset = byName.getValue(name)
        // Sin hash no se instala: no hay forma de saber que el archivo llegó entero.
        val sha = asset.optString("digest").takeIf { !asset.isNull("digest") && it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return null
        return Release(
            version = version,
            changelog = changelogSection(o.optString("body"), spanish),
            apkName = name,
            url = asset.optString("browser_download_url"),
            size = asset.optLong("size"),
            sha256 = sha.lowercase(),
        )
    }
}
