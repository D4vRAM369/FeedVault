package com.d4vram.feedvault.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [Post::class, Media::class, Category::class, Tag::class, PostTagCrossRef::class, PostFts::class],
    version = 1,
    exportSchema = true,
)
abstract class FeedVaultDatabase : RoomDatabase() {
    abstract fun postDao(): PostDao
}
