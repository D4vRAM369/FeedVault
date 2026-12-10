package com.d4vram.feedvault.save

import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.data.Category
import com.d4vram.feedvault.data.Post
import com.d4vram.feedvault.data.PostTagCrossRef
import com.d4vram.feedvault.data.SaveStatus
import com.d4vram.feedvault.extract.ExtractorRegistry
import com.d4vram.feedvault.model.Network
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransferTest {
    private lateinit var app: FeedVaultApp
    private val dao get() = app.container.postDao
    private val transfer get() = app.container.transfer

    @Before fun setUp() { app = testApp(ExtractorRegistry(emptyList(), FakeExtractor(Network.WEB, fails = false))) }
    @After fun tearDown() = app.container.db.close()

    private suspend fun post(url: String, categoryId: Long? = null, note: String? = null, favorite: Boolean = false, network: Network = Network.WEB, text: String? = "mío") =
        dao.insertOrGetId(
            Post(
                canonicalUrl = url, originalUrl = url, network = network, title = "t", text = text, authorName = null, authorHandle = null,
                authorAvatarPath = null, publishedAt = null, savedAt = 1, status = SaveStatus.OK, failureReason = null, categoryId = categoryId,
                favorite = favorite, note = note,
            ),
        )

    private suspend fun category(name: String) = dao.insertCategory(Category(name = name, colorArgb = 1, icon = null, position = 0))

    private fun incoming(vararg posts: TransferPost, categories: List<TransferCategory> = listOf(TransferCategory("GTA VI", 7, "gamepad"))) =
        TransferFile(categories, posts.toList(), 0)

    private fun tp(url: String, category: String? = "GTA VI", tags: List<String> = emptyList(), note: String? = "de mi amigo", favorite: Boolean = true) =
        TransferPost(url, null, "Título", "texto", "autor", "@a", null, null, category, tags, favorite, note, null)

    private suspend fun importAll(file: TransferFile, conflict: CategoryConflict = CategoryConflict.MERGE, duplicates: DuplicateMode = DuplicateMode.SKIP): List<Long> {
        val preview = transfer.preview(file)
        return transfer.import(preview, preview.perCategory.map { it.name }.toSet(), conflict, includeUncategorized = true, duplicates = duplicates)
    }

    @Test fun export_onlySelectedCategories_excludesLocal() = runTest {
        val gta = category("GTA VI")
        val food = category("Recetas")
        val a = post("https://a.com/1", gta)
        post("https://a.com/2", food)
        post("local:abc", gta, network = Network.LOCAL)
        dao.addTag(PostTagCrossRef(a, dao.tagId("trailer")))
        val file = transfer.export(setOf(gta))
        assertEquals(listOf("https://a.com/1"), file.posts.map { it.url })
        assertEquals(listOf("GTA VI"), file.categories.map { it.name })
        assertEquals(listOf("trailer"), file.posts.single().tags)
        assertEquals("GTA VI", file.posts.single().category)
    }

    @Test fun export_all_includesUncategorized() = runTest {
        post("https://a.com/1")
        assertEquals(1, transfer.export(null).posts.size)
    }

    @Test fun import_newPosts_partialImported() = runTest {
        val ids = importAll(incoming(tp("https://a.com/1", tags = listOf("hype"))))
        val p = dao.getById(ids.single())!!
        assertEquals(SaveStatus.PARTIAL, p.status)
        assertEquals(REASON_IMPORTED, p.failureReason)
        assertEquals("de mi amigo", p.note)
        assertTrue(p.favorite)
        assertEquals("GTA VI", dao.categories().single { it.id == p.categoryId }.name)
        assertEquals(listOf("hype"), dao.observeTagsFor(p.id).first().map { it.name })
    }

    @Test fun import_twice_noDuplicates() = runTest {
        val file = incoming(tp("https://a.com/1", tags = listOf("hype")))
        importAll(file)
        val second = importAll(file)
        assertTrue(second.isEmpty())
        assertEquals(1, dao.categories().size)
        assertEquals(1, dao.observeTags().first().size)
        assertEquals(1, dao.observeCount().first())
    }

    @Test fun import_existing_keepsNoteFavoriteText_addsTags() = runTest {
        val id = post("https://a.com/1", note = "mi nota", favorite = false)
        dao.addTag(PostTagCrossRef(id, dao.tagId("mía")))
        importAll(incoming(tp("https://a.com/1", tags = listOf("hype"))))
        val p = dao.getById(id)!!
        assertEquals("mi nota", p.note)
        assertEquals(false, p.favorite)
        assertEquals("mío", p.text)
        assertEquals(SaveStatus.OK, p.status)
        assertEquals(listOf("hype", "mía"), dao.observeTagsFor(id).first().map { it.name })
    }

    @Test fun import_existingWithoutCategory_getsIt_withOther_keepsOwn() = runTest {
        val food = category("Recetas")
        val free = post("https://a.com/1")
        val owned = post("https://a.com/2", food)
        importAll(incoming(tp("https://a.com/1"), tp("https://a.com/2")))
        val gta = dao.categories().single { it.name == "GTA VI" }.id
        assertEquals(gta, dao.getById(free)!!.categoryId)
        assertEquals(food, dao.getById(owned)!!.categoryId)
    }

    @Test fun import_caseInsensitiveMerge() = runTest {
        val gta = category("gta vi")
        val ids = importAll(incoming(tp("https://a.com/1")))
        assertEquals(1, dao.categories().size)
        assertEquals(gta, dao.getById(ids.single())!!.categoryId)
    }

    @Test fun import_copy_createsSuffixed() = runTest {
        category("GTA VI")
        val ids = importAll(incoming(tp("https://a.com/1")), CategoryConflict.COPY)
        val names = dao.categories().map { it.name }
        assertEquals(listOf("GTA VI", "GTA VI (2)"), names)
        assertEquals("GTA VI (2)", dao.categories().single { it.id == dao.getById(ids.single())!!.categoryId }.name)
    }

    @Test fun import_copy_twice_noEmptyDuplicateCategories() = runTest {
        category("GTA VI")
        val file = incoming(tp("https://a.com/1"))
        importAll(file, CategoryConflict.COPY)
        importAll(file, CategoryConflict.COPY) // ya lo tiene: no debe crear «GTA VI (3)» vacía
        assertEquals(listOf("GTA VI", "GTA VI (2)"), dao.categories().map { it.name })
    }

    @Test fun import_onlySelectedCategories() = runTest {
        val file = incoming(tp("https://a.com/1"), tp("https://a.com/2", category = "Recetas"), tp("https://a.com/3", category = null),
            categories = listOf(TransferCategory("GTA VI", 7, null), TransferCategory("Recetas", 8, null)))
        val preview = transfer.preview(file)
        val ids = transfer.import(preview, setOf("Recetas"), CategoryConflict.MERGE, includeUncategorized = false)
        assertEquals(listOf("https://a.com/2"), ids.map { dao.getById(it)!!.canonicalUrl })
        assertEquals(listOf("Recetas"), dao.categories().map { it.name })
    }

    @Test fun preview_counts() = runTest {
        category("GTA VI")
        post("https://a.com/1")
        val preview = transfer.preview(incoming(tp("https://a.com/1"), tp("https://a.com/2"), tp("not a url"), tp("https://a.com/3", category = null)))
        val gta = preview.perCategory.single()
        assertEquals(CategoryPreview("GTA VI", exists = true, newPosts = 1, existing = 1), gta)
        assertEquals(1, preview.uncategorized)
        assertEquals(2, preview.newPosts)
        assertEquals(1, preview.existing)
        assertEquals(1, preview.discarded)
    }

    @Test fun import_overwrite_replacesDataAndTags_keepsWhatFileLeavesEmpty() = runTest {
        val other = category("Otra")
        val id = post("https://a.com/1", other, note = "mi nota", favorite = false)
        dao.addTag(PostTagCrossRef(id, dao.tagId("vieja")))
        importAll(incoming(tp("https://a.com/1", tags = listOf("nueva"), note = null, favorite = true)), duplicates = DuplicateMode.OVERWRITE)
        val p = dao.getById(id)!!
        assertEquals("texto", p.text)
        assertEquals("Título", p.title)
        assertTrue(p.favorite)
        assertEquals("mi nota", p.note) // el archivo no trae nota: se queda la tuya
        assertEquals(SaveStatus.OK, p.status) // sus medios no se tocan
        assertEquals("GTA VI", dao.categories().single { it.id == p.categoryId }.name)
        assertEquals(listOf("nueva"), dao.observeTagsFor(id).first().map { it.name })
    }

    @Test fun import_skip_leavesExistingInItsCategory() = runTest {
        val other = category("Otra")
        val id = post("https://a.com/1", other, note = "mi nota")
        importAll(incoming(tp("https://a.com/1")), duplicates = DuplicateMode.SKIP)
        val p = dao.getById(id)!!
        assertEquals("mío", p.text)
        assertEquals(other, p.categoryId)
    }

    @Test fun import_replaceCategory_postsNotInFileLeaveIt() = runTest {
        val gta = category("GTA VI")
        val kept = post("https://a.com/1", gta)
        val gone = post("https://a.com/2", gta)
        val elsewhere = post("https://a.com/3", category("Otra"))
        importAll(incoming(tp("https://a.com/1"), tp("https://a.com/4")), duplicates = DuplicateMode.REPLACE)
        assertEquals(gta, dao.getById(kept)!!.categoryId)
        assertEquals("texto", dao.getById(kept)!!.text) // reemplazar también sobrescribe
        assertEquals(null, dao.getById(gone)!!.categoryId) // pasa a «Sin categoría», no se borra
        assertTrue(dao.getById(elsewhere)!!.categoryId != null)
        assertEquals(2, dao.postIdsIn(gta).size) // el que se quedó + el nuevo del archivo
    }

    @Test fun import_replace_withCopy_removesNothing() = runTest {
        val gta = category("GTA VI")
        val mine = post("https://a.com/2", gta)
        importAll(incoming(tp("https://a.com/1")), conflict = CategoryConflict.COPY, duplicates = DuplicateMode.REPLACE)
        assertEquals(gta, dao.getById(mine)!!.categoryId)
    }
}
