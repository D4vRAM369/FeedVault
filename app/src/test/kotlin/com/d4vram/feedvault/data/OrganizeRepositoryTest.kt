package com.d4vram.feedvault.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OrganizeRepositoryTest {
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao
    private lateinit var repo: OrganizeRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java).allowMainThreadQueries().build()
        dao = db.postDao()
        repo = OrganizeRepository(dao)
    }

    @After fun tearDown() = db.close()

    private suspend fun post(n: Int) = dao.insertOrGetId(
        Post(
            canonicalUrl = "https://a.com/$n", originalUrl = "https://a.com/$n", network = Network.WEB, title = null, text = null,
            authorName = null, authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = n.toLong(),
            status = SaveStatus.OK, failureReason = null, categoryId = null,
        ),
    )

    private suspend fun links() = dao.observeTagLinks().first().map { it.postId to it.tagId }.toSet()

    @Test fun create_tag_reuses_name_ignoring_case_and_hash() = runTest {
        val p = post(1)
        val a = repo.createTag("Cocina", p)!!
        val b = repo.createTag(" #cocina ", p)!!
        assertEquals(a, b)
        assertEquals(1, dao.observeTags().first().size)
        assertNull(repo.createTag(" # "))
    }

    @Test fun merge_moves_links_without_duplicates_and_removes_source() = runTest {
        val p1 = post(1); val p2 = post(2)
        val from = repo.createTag("libros", p1)!!
        repo.setTagged(p2, from, true)
        val into = repo.createTag("lectura", p1)!! // p1 ya la tiene: no se duplica
        repo.mergeTags(from, into)
        assertEquals(setOf(p1 to into, p2 to into), links())
        assertEquals(listOf("lectura"), dao.observeTags().first().map { it.name })
    }

    @Test fun rename_to_existing_name_merges() = runTest {
        val p = post(1)
        val a = repo.createTag("viajes", p)!!
        val b = repo.createTag("azores", post(2))!!
        assertTrue(repo.renameTag(b, "Viajes"))
        assertEquals(listOf(a), dao.observeTags().first().map { it.id })
        assertFalse(repo.renameTag(a, "travel"))
        assertEquals("travel", dao.observeTags().first().single().name)
    }

    @Test fun delete_category_leaves_posts_unsorted() = runTest {
        repo.saveCategory(null, "Lectura", 1, "menu_book")
        val cat = dao.categories().single()
        val p = post(1)
        repo.moveTo(p, cat.id)
        repo.deleteCategory(cat.id)
        assertNull(dao.getById(p)!!.categoryId)
    }

    @Test fun new_categories_go_last_and_move_renumbers() = runTest {
        listOf("A", "B", "C").forEach { repo.saveCategory(null, it, 1, "bookmark") }
        val c = dao.categories().first { it.name == "C" }
        repo.moveCategory(c.id, -1)
        assertEquals(listOf("A", "C", "B"), dao.categories().map { it.name })
        assertEquals(listOf(0, 1, 2), dao.categories().map { it.position })
        // Arrastre de varias filas: un solo salto de n puestos, recortado al borde.
        repo.moveCategory(dao.categories().first { it.name == "A" }.id, 5)
        assertEquals(listOf("C", "B", "A"), dao.categories().map { it.name })
        assertEquals(listOf(0, 1, 2), dao.categories().map { it.position })
    }

    @Test fun reordered_is_pure_and_clamped() {
        val list = listOf(Category(1, "A", 0, null, 0), Category(2, "B", 0, null, 1))
        assertEquals(listOf(2L, 1L), list.reordered(2, -1).map { it.id })
        assertEquals(list, list.reordered(1, -1)) // ya está arriba
        assertEquals(list, list.reordered(9, 1))
    }

    @Test fun archive_hides_from_library() = runTest {
        val p = post(1)
        repo.setArchived(p, true)
        assertTrue(dao.observeLibrary().first().isEmpty())
        repo.setArchived(p, false)
        assertEquals(1, dao.observeLibrary().first().size)
    }
}
