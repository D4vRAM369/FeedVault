package com.d4vram.feedvault.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PostDaoTest {
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.postDao()
    }

    @After fun tearDown() = db.close()

    private fun post(url: String, text: String? = null, categoryId: Long? = null) = Post(
        canonicalUrl = url, originalUrl = url, network = Network.WEB, title = null, text = text, authorName = null,
        authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = 1L,
        status = SaveStatus.PENDING, failureReason = null, categoryId = categoryId,
    )

    private fun sql(statement: String) = db.openHelper.writableDatabase.execSQL(statement)

    @Test fun insert_same_url_twice_returns_same_id() = runTest {
        val first = dao.insertOrGetId(post("https://a.com/1"))
        val second = dao.insertOrGetId(post("https://a.com/1"))
        assertEquals(first, second)
    }

    @Test fun search_finds_word_in_text() = runTest {
        dao.insertOrGetId(post("https://a.com/1", text = "receta de pan de masa madre"))
        dao.insertOrGetId(post("https://a.com/2", text = "otra cosa"))
        assertEquals(1, dao.search("masa").size)
    }

    @Test fun search_ignores_case_and_accents() = runTest {
        dao.insertOrGetId(post("https://a.com/1", text = "Una Canción preciosa"))
        assertEquals(1, dao.search("cancion").size)
    }

    @Test fun search_sees_updated_text() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        dao.update(dao.getById(id)!!.copy(text = "texto extraído después"))
        assertEquals(id, dao.search("extraído").single().id)
    }

    @Test fun delete_post_cascades_media() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        dao.replaceMedia(id, listOf(Media(postId = id, type = MediaType.IMAGE, localPath = null, sourceUrl = "https://a.com/i.jpg", width = null, height = null, durationMs = null, position = 0)))
        assertEquals(1, dao.mediaFor(id).size)
        dao.delete(dao.getById(id)!!)
        assertEquals(0, dao.mediaFor(id).size)
    }

    @Test(expected = android.database.sqlite.SQLiteConstraintException::class)
    fun tag_names_are_unique_ignoring_case() {
        sql("INSERT INTO Tag (name) VALUES ('Cocina')")
        sql("INSERT INTO Tag (name) VALUES ('cocina')")
    }

    @Test fun deleting_category_keeps_post_with_null_category() = runTest {
        sql("INSERT INTO Category (id, name, colorArgb, icon, position) VALUES (7, 'Cocina', 0, NULL, 0)")
        val id = dao.insertOrGetId(post("https://a.com/1", categoryId = 7))
        sql("DELETE FROM Category WHERE id = 7")
        assertNull(dao.getById(id)!!.categoryId)
    }
}
