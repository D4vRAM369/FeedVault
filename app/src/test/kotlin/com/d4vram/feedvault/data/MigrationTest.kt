package com.d4vram.feedvault.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun migrateAndCheck(version: Int, vararg migrations: Migration = FeedVaultDatabase.MIGRATIONS) = runTest {
        val file = oldDatabase(version)
        val db = Room.databaseBuilder(context, FeedVaultDatabase::class.java, file.path)
            .addMigrations(*migrations).allowMainThreadQueries().build()
        try {
            val dao = db.postDao()
            assertEquals(5, db.openHelper.readableDatabase.version)
            assertEquals(2, dao.search("gatito").size) // el índice FTS sigue lleno
            assertEquals(1, dao.mediaFor(1).size) // los medios no se borran en cascada
            db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
            assertEquals(0, db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { it.count })
            db.openHelper.readableDatabase.query("PRAGMA table_info(Post)").use { c ->
                val columns = generateSequence { if (c.moveToNext()) c.getString(1) else null }.toList()
                assertFalse("isStory" in columns)
                assertTrue("deadFails" in columns)
                assertTrue("flair" in columns)
            }
            dao.getById(2)?.let { dao.update(it.copy(title = "perrito")) } // los triggers FTS siguen funcionando
            assertEquals(1, dao.search("perrito").size)
        } finally {
            db.close()
        }
    }

    @Test fun v1_reaches_v3_untouched() = migrateAndCheck(1)

    @Test fun v3_gets_dead_fails_starting_at_zero() = migrateAndCheck(3)

    @Test fun v4_gets_an_empty_flair() = migrateAndCheck(4)

    @Test fun v2_from_opencode_reaches_v3_keeping_posts_media_and_search() = migrateAndCheck(2)

    /** Android anterior a 14 (SQLite < 3.35): sin DROP COLUMN, se reconstruye la tabla. */
    @Test fun v2_on_old_sqlite_rebuilds_the_table_keeping_everything() = migrateAndCheck(
        2,
        FeedVaultDatabase.MIGRATION_1_3,
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = FeedVaultDatabase.rebuildPostWithoutIsStory(db)
        },
        FeedVaultDatabase.MIGRATION_3_4,
        FeedVaultDatabase.MIGRATION_4_5,
    )

    @Test fun drop_column_needs_sqlite_3_35() {
        assertTrue(FeedVaultDatabase.supportsDropColumn("3.35.0"))
        assertTrue(FeedVaultDatabase.supportsDropColumn("3.46.1"))
        assertFalse(FeedVaultDatabase.supportsDropColumn("3.32.2"))
        assertFalse(FeedVaultDatabase.supportsDropColumn("3.22.0"))
    }
}
