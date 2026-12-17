package com.d4vram.feedvault.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1: el esquema de siempre. v2: el de OpenCode (columna `Post.isStory`), que llegó a instalaciones reales y no
 * está en `main`. v3: el mismo esquema que v1, para que ambas lleguen al mismo sitio sin perder nada (D-025).
 */
@Database(
    entities = [Post::class, Media::class, Category::class, Tag::class, PostTagCrossRef::class, PostFts::class, Highlight::class],
    version = 9,
    exportSchema = true,
)
abstract class FeedVaultDatabase : RoomDatabase() {
    abstract fun postDao(): PostDao
    abstract fun highlightDao(): HighlightDao

    companion object {
        /** v1 y v3 son el mismo esquema: solo sube el número. */
        val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        /**
         * Quita `isStory`. Con SQLite 3.35+ (Android 14+), DROP COLUMN: no toca rowids, medios ni el índice FTS4.
         * En móviles más viejos (una copia v2 importada ahí) se reconstruye la tabla: ver [rebuildPostWithoutIsStory].
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val version = db.query("SELECT sqlite_version()").use { it.moveToFirst(); it.getString(0) }
                if (supportsDropColumn(version)) db.execSQL("ALTER TABLE `Post` DROP COLUMN `isStory`")
                else rebuildPostWithoutIsStory(db)
            }
        }

        internal fun supportsDropColumn(sqliteVersion: String): Boolean {
            val (major, minor) = sqliteVersion.split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0)
            return major > 3 || (major == 3 && minor >= 35)
        }

        /**
         * Copia Post a una tabla nueva sin `isStory` y la cambia por la vieja. Room migra dentro de una transacción,
         * donde `PRAGMA foreign_keys=OFF` no hace nada; por eso Media y PostTagCrossRef se guardan antes del DROP
         * (su ON DELETE CASCADE los borraría si las claves foráneas estuvieran activas) y se reponen después.
         * Los triggers FTS4 caen con la tabla y se recrean; el índice FTS conserva los docid porque los id no cambian.
         */
        internal fun rebuildPostWithoutIsStory(db: SupportSQLiteDatabase) {
            val columns = "`id`, `canonicalUrl`, `originalUrl`, `network`, `title`, `text`, `authorName`, `authorHandle`, " +
                "`authorAvatarPath`, `publishedAt`, `savedAt`, `status`, `failureReason`, `categoryId`, `favorite`, " +
                "`archived`, `openCount`, `lastSeenAt`, `note`"
            listOf(
                "CREATE TEMP TABLE keep_Media AS SELECT * FROM `Media`",
                "CREATE TEMP TABLE keep_PostTag AS SELECT * FROM `PostTagCrossRef`",
                "CREATE TABLE `Post_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `canonicalUrl` TEXT NOT NULL, " +
                    "`originalUrl` TEXT NOT NULL, `network` TEXT NOT NULL, `title` TEXT, `text` TEXT, `authorName` TEXT, " +
                    "`authorHandle` TEXT, `authorAvatarPath` TEXT, `publishedAt` INTEGER, `savedAt` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, `failureReason` TEXT, `categoryId` INTEGER, `favorite` INTEGER NOT NULL, " +
                    "`archived` INTEGER NOT NULL, `openCount` INTEGER NOT NULL, `lastSeenAt` INTEGER, `note` TEXT, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `Category`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                "INSERT INTO `Post_new` ($columns) SELECT $columns FROM `Post`",
                "DROP TABLE `Post`",
                "ALTER TABLE `Post_new` RENAME TO `Post`",
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_Post_canonicalUrl` ON `Post` (`canonicalUrl`)",
                "CREATE INDEX IF NOT EXISTS `index_Post_categoryId` ON `Post` (`categoryId`)",
                "INSERT OR IGNORE INTO `Media` SELECT * FROM keep_Media",
                "INSERT OR IGNORE INTO `PostTagCrossRef` SELECT * FROM keep_PostTag",
                "DROP TABLE keep_Media",
                "DROP TABLE keep_PostTag",
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_PostFts_BEFORE_UPDATE BEFORE UPDATE ON `Post` BEGIN DELETE FROM `PostFts` WHERE `docid`=OLD.`rowid`; END",
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_PostFts_BEFORE_DELETE BEFORE DELETE ON `Post` BEGIN DELETE FROM `PostFts` WHERE `docid`=OLD.`rowid`; END",
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_PostFts_AFTER_UPDATE AFTER UPDATE ON `Post` BEGIN INSERT INTO `PostFts`(`docid`, `title`, `text`, `authorName`, `authorHandle`, `note`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`text`, NEW.`authorName`, NEW.`authorHandle`, NEW.`note`); END",
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_PostFts_AFTER_INSERT AFTER INSERT ON `Post` BEGIN INSERT INTO `PostFts`(`docid`, `title`, `text`, `authorName`, `authorHandle`, `note`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`text`, NEW.`authorName`, NEW.`authorHandle`, NEW.`note`); END",
            ).forEach(db::execSQL)
        }

        /** v4: `Post.deadFails`, cuántas veces seguidas acabó sin salida. Los posts que ya había empiezan en 0. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `deadFails` INTEGER NOT NULL DEFAULT 0")
        }

        /**
         * v5: flair de Reddit (columna nueva y nula: los posts ya guardados quedan sin flair hasta que se regeneren) y
         * enlaces de Quora sin los parámetros del compartido (`?srid=` identifica a quien lo pasó), como ya hace UrlNormalizer.
         * OR IGNORE: si al limpiarlo chocara con otro post ya guardado (índice único), ese se queda como estaba; nunca falla.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `flair` TEXT")
                db.execSQL(
                    "UPDATE OR IGNORE `Post` SET `canonicalUrl` = substr(`canonicalUrl`, 1, instr(`canonicalUrl`, '?') - 1) " +
                        "WHERE `network` = 'QUORA' AND instr(`canonicalUrl`, '?') > 0 " +
                        "AND (`canonicalUrl` LIKE 'https://quora.com/%' OR `canonicalUrl` LIKE 'https://%.quora.com/%')",
                )
                db.execSQL("UPDATE `Post` SET `originalUrl` = `canonicalUrl` WHERE `network` = 'QUORA' AND `originalUrl` LIKE '%quora.com/%?%'")
            }
        }

        /** Los posts de v5 se conservan en su vista actual. NULL identifica un post fuera de la papelera. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `trashedAt` INTEGER")
        }

        /** v7: «Otra vez más tarde» (Marea M2). NULL = sin aplazar: los posts que ya había siguen igual. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `snoozedUntil` INTEGER")
        }

        /** v8: Rescatado. NULL en las dos = sin comprobar: los posts que ya había no salen como rescatados. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `goneAt` INTEGER")
                db.execSQL("ALTER TABLE `Post` ADD COLUMN `checkedAt` INTEGER")
            }
        }

        /** v9: subrayados. Tabla nueva y vacía: los posts no cambian. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `Highlight` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `postId` INTEGER NOT NULL, " +
                        "`quote` TEXT NOT NULL, `color` INTEGER NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL, `lastSeenAt` INTEGER, " +
                        "`snoozedUntil` INTEGER, FOREIGN KEY(`postId`) REFERENCES `Post`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_Highlight_postId` ON `Highlight` (`postId`)")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_3, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
    }
}
