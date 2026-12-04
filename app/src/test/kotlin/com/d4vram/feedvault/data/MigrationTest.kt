package com.d4vram.feedvault.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Bases v1 (la de siempre) y v2 (la de OpenCode, en la diaria de Brian) llegan a v3 sin perder posts, medios ni búsqueda. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Crea un archivo con el esquema exportado de [version] (tablas, triggers FTS y hash de Room) y dos posts con un medio. */
    private fun oldDatabase(version: Int): File {
        val schema = JSONObject(File("schemas/com.d4vram.feedvault.data.FeedVaultDatabase/$version.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("migration-$version.db").apply { parentFile?.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val name = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", name))
                e.optJSONArray("indices")?.let { ix -> for (j in 0 until ix.length()) db.execSQL(ix.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", name)) }
                e.optJSONArray("contentSyncTriggers")?.let { t -> for (j in 0 until t.length()) db.execSQL(t.getString(j)) }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            val story = if (version == 2) ", isStory" to ", 1" else "" to ""
            for (id in 1..2) {
                db.execSQL(
                    "INSERT INTO Post (id, canonicalUrl, originalUrl, network, title, savedAt, status, favorite, archived, openCount${story.first}) " +
                        "VALUES ($id, 'https://example.com/$id', 'https://example.com/$id', 'INSTAGRAM', 'gatito $id', $id, 'OK', 0, 0, 0${story.second})",
                )
            }
            db.execSQL("INSERT INTO Media (postId, type, sourceUrl, localPath, position) VALUES (1, 'VIDEO', 'https://cdn.example.com/v.mp4', 'media/1/0.mp4', 0)")
            db.version = version
        }
        return file
    }

    private fun migrateAndCheck(version: Int) = runTest {
        val file = oldDatabase(version)
        val db = Room.databaseBuilder(context, FeedVaultDatabase::class.java, file.path)
            .addMigrations(*FeedVaultDatabase.MIGRATIONS).allowMainThreadQueries().build()
        try {
            val dao = db.postDao()
            assertEquals(3, db.openHelper.readableDatabase.version)
            assertEquals(2, dao.search("gatito").size) // el índice FTS sigue lleno
            assertEquals(1, dao.mediaFor(1).size) // los medios no se borran en cascada
            db.openHelper.readableDatabase.query("PRAGMA table_info(Post)").use { c ->
                val columns = generateSequence { if (c.moveToNext()) c.getString(1) else null }.toList()
                assertFalse("isStory" in columns)
            }
            dao.getById(2)?.let { dao.update(it.copy(title = "perrito")) } // los triggers FTS siguen funcionando
            assertEquals(1, dao.search("perrito").size)
        } finally {
            db.close()
        }
    }

    @Test fun v1_reaches_v3_untouched() = migrateAndCheck(1)

    @Test fun v2_from_opencode_reaches_v3_keeping_posts_media_and_search() = migrateAndCheck(2)
}
