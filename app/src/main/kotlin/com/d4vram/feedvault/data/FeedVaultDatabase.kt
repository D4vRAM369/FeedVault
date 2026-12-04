package com.d4vram.feedvault.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1: el esquema de siempre. v2: el de OpenCode (columna `Post.isStory`), que llegó a la app diaria de Brian y no
 * está en `main`. v3: el mismo esquema que v1, para que ambas lleguen al mismo sitio sin perder nada (D-025).
 */
@Database(
    entities = [Post::class, Media::class, Category::class, Tag::class, PostTagCrossRef::class, PostFts::class],
    version = 3,
    exportSchema = true,
)
abstract class FeedVaultDatabase : RoomDatabase() {
    abstract fun postDao(): PostDao

    companion object {
        /** v1 y v3 son el mismo esquema: solo sube el número. */
        val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        /**
         * Quita `isStory`. DROP COLUMN en vez de reconstruir la tabla: un DROP TABLE Post borraría en cascada los
         * Media (ON DELETE CASCADE), y así se conservan rowids, el índice FTS4 y sus triggers tal cual.
         * ponytail: DROP COLUMN pide SQLite 3.35 (Android 14+). La v2 solo existió en builds de prueba en un móvil
         * con Android 16; si apareciera en un Android viejo, reconstruir la tabla con foreign_keys apagado.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `Post` DROP COLUMN `isStory`")
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_3, MIGRATION_2_3)
    }
}
