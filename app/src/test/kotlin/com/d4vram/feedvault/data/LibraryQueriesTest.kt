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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Consultas nuevas de la fase 4 (biblioteca, lector, búsqueda) y VaultRepository. */
@RunWith(RobolectricTestRunner::class)
class LibraryQueriesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: FeedVaultDatabase
    private lateinit var dao: PostDao
    private lateinit var mediaRoot: File
    private lateinit var vault: VaultRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FeedVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.postDao()
        mediaRoot = tmp.newFolder("media")
        vault = VaultRepository(dao, mediaRoot, now = { 42L })
    }

    @After fun tearDown() = db.close()

    private fun post(url: String, text: String? = null, savedAt: Long = 1L, archived: Boolean = false) = Post(
        canonicalUrl = url, originalUrl = url, network = Network.WEB, title = null, text = text, authorName = null,
        authorHandle = null, authorAvatarPath = null, publishedAt = null, savedAt = savedAt,
        status = SaveStatus.OK, failureReason = null, categoryId = null, archived = archived,
    )

    @Test fun posts_due_for_an_original_check() = runTest {
        val fresh = dao.insertOrGetId(post("https://a.com/fresh", savedAt = 3))
        val old = dao.insertOrGetId(post("https://a.com/old", savedAt = 2))
        val never = dao.insertOrGetId(post("https://a.com/never", savedAt = 1))
        val reddit = dao.insertOrGetId(post("https://reddit.com/r/a/comments/x/").copy(network = Network.REDDIT))
        dao.setOriginalState(fresh, goneAt = null, checkedAt = 900)
        dao.setOriginalState(old, goneAt = 50, checkedAt = 100)
        // Sin comprobar primero, luego el más antiguo; lo comprobado hace poco y las redes no pedidas, fuera.
        assertEquals(listOf(never, old), dao.dueForCheck(listOf(Network.WEB), before = 500, limit = 10).map { it.id })
        assertEquals(listOf(never), dao.dueForCheck(listOf(Network.WEB), before = 500, limit = 1).map { it.id })
        assertTrue(reddit !in dao.dueForCheck(listOf(Network.WEB), before = 500, limit = 10).map { it.id })
    }

    @Test fun library_hides_archived_and_sorts_newest_first() = runTest {
        dao.insertOrGetId(post("https://a.com/old", savedAt = 1))
        dao.insertOrGetId(post("https://a.com/new", savedAt = 2))
        dao.insertOrGetId(post("https://a.com/archived", savedAt = 3, archived = true))
        val urls = dao.observeLibrary().first().map { it.post.canonicalUrl }
        assertEquals(listOf("https://a.com/new", "https://a.com/old"), urls)
    }

    @Test fun search_with_media_includes_archived() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1", text = "marea baja", archived = true))
        dao.replaceMedia(id, listOf(Media(postId = id, type = MediaType.IMAGE, localPath = "$id/0.jpg", sourceUrl = "s", width = 1, height = 1, durationMs = null, position = 0)))
        val hits = dao.observeSearch("marea*").first()
        assertEquals(id, hits.single().post.id)
        assertEquals(1, hits.single().media.size)
    }

    @Test fun favorite_note_and_opened() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        vault.setFavorite(id, true)
        vault.setNote(id, "  volver en octubre  ")
        vault.markOpened(id)
        vault.markOpened(id)
        val p = dao.getById(id)!!
        assertTrue(p.favorite)
        assertEquals("volver en octubre", p.note)
        assertEquals(2, p.openCount)
        assertEquals(42L, p.lastSeenAt)
        vault.setNote(id, "   ")
        assertNull(dao.getById(id)!!.note)
    }

    @Test fun note_is_searchable() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1", text = "otra cosa"))
        vault.setNote(id, "receta de la abuela")
        assertEquals(id, dao.observeSearch("abuela*").first().single().post.id)
    }

    @Test fun pasted_text_is_trimmed_and_searchable() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        vault.setText(id, "  texto pegado del original  ")
        assertEquals("texto pegado del original", dao.getById(id)!!.text)
        assertEquals(id, dao.observeSearch("pegado*").first().single().post.id)
    }

    @Test fun reddit_capture_fills_partial_post() = runTest {
        val id = dao.insertOrGetId(post("https://www.reddit.com/r/ejemplo/comments/abc123/").copy(network = Network.REDDIT, status = SaveStatus.PARTIAL, title = "solo título"))
        val html = javaClass.getResource("/fixtures/reddit/page_text.html")!!.readText()
        val capture = com.d4vram.feedvault.save.PageCapture(dao, com.d4vram.feedvault.save.MediaDownloader(com.d4vram.feedvault.extract.Http.client(), mediaRoot))
        assertEquals(SaveStatus.OK, capture.save(id, html))
        val p = dao.getById(id)!!
        assertEquals("Programación con IA: lo que aprendí", p.title)
        assertTrue(p.text!!.startsWith("Primer párrafo"))
        assertEquals("u/usuario_ejemplo", p.authorHandle)
    }

    @Test fun x_article_capture_replaces_text_and_title_and_keeps_the_tweet() = runTest {
        // Lo que dejó el CDN: tuit + título + resumen, PARCIAL. La captura trae el artículo entero.
        val id = dao.insertOrGetId(post("https://x.com/anaprueba/status/31", text = "Tuit del CDN\n\n## Mi artículo\n\nResumen")
            .copy(network = Network.X, status = SaveStatus.PARTIAL, authorHandle = "@anaprueba"))
        val html = javaClass.getResource("/fixtures/x/page_article.html")!!.readText().replace(Regex("<h1[^>]*>.*?</h1>"), "<h1>Mi artículo</h1>")
        val offline = okhttp3.OkHttpClient.Builder().addInterceptor { throw java.io.IOException("offline") }.build()
        val status = com.d4vram.feedvault.save.PageCapture(dao, com.d4vram.feedvault.save.MediaDownloader(offline, mediaRoot)).save(id, html)
        val p = dao.getById(id)!!
        assertEquals("Mi artículo", p.title)
        assertTrue(p.text!!.startsWith("Tuit del CDN\n\n## Mi artículo\n\n## Parte"))
        assertEquals("@anaprueba", p.authorHandle)
        assertEquals(3, dao.mediaFor(id).size)
        assertEquals(SaveStatus.PARTIAL, status) // sin red, los medios fallan
    }

    @Test fun quora_image_only_capture_clears_a_wrong_text() = runTest {
        val id = dao.insertOrGetId(post("https://espacio.quora.com/ti-1").copy(network = Network.QUORA, text = "Un comentario de otra persona"))
        val html = javaClass.getResource("/fixtures/quora/post_image_only.html")!!.readText()
        val offline = okhttp3.OkHttpClient.Builder().addInterceptor { throw java.io.IOException("offline") }.build()
        com.d4vram.feedvault.save.PageCapture(dao, com.d4vram.feedvault.save.MediaDownloader(offline, mediaRoot)).save(id, html)
        assertNull(dao.getById(id)!!.text)
    }

    @Test fun threads_share_link_takes_the_post_url_and_drops_the_placeholder_title() = runTest {
        // Un enlace threads.com/share/… dice quién lo compartió: al capturar se cambia por la URL del post.
        val id = dao.insertOrGetId(post("https://threads.com/share/AbC123").copy(network = Network.THREADS, title = "Threads"))
        val html = javaClass.getResource("/fixtures/threads/page_image.html")!!.readText()
        val offline = okhttp3.OkHttpClient.Builder().addInterceptor { throw java.io.IOException("offline") }.build()
        com.d4vram.feedvault.save.PageCapture(dao, com.d4vram.feedvault.save.MediaDownloader(offline, mediaRoot))
            .save(id, html, "https://www.threads.com/@someone/post/DggKLJIJTM7?xmt=abc&slof=1")
        val p = dao.getById(id)!!
        assertEquals("https://threads.com/@someone/post/DggKLJIJTM7", p.canonicalUrl)
        assertEquals("https://threads.com/@someone/post/DggKLJIJTM7", p.originalUrl)
        assertNull(p.title)
    }

    @Test fun trash_hides_posts_but_restores_media_tags_and_organization() = runTest {
        val cat = dao.insertCategory(Category(name = "Libros", colorArgb = 0, icon = null, position = 0))
        val original = post("https://example.com/1", text = "marea").copy(categoryId = cat, favorite = true, note = "guardar")
        val id = dao.insertOrGetId(original)
        val link = PostTagCrossRef(id, dao.tagId("lectura"))
        dao.addTag(link)
        val file = File(mediaRoot, "$id/0.jpg").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }
        dao.replaceMedia(id, listOf(Media(postId = id, type = MediaType.IMAGE, localPath = "$id/0.jpg", sourceUrl = "s", width = 1, height = 1, durationMs = null, position = 0)))

        vault.trash(id)
        assertNull(dao.getById(id))
        assertNull(dao.observeWithMedia(id).first())
        assertTrue(dao.observeLibrary().first().isEmpty())
        assertTrue(dao.observeAllWithMedia().first().isEmpty())
        assertTrue(dao.search("marea").isEmpty())
        assertTrue(dao.observeSearch("marea*").first().isEmpty())
        assertTrue(dao.postsForExport().isEmpty())
        assertTrue(dao.tagNames().isEmpty())
        assertTrue(dao.observeTagCounts().first().isEmpty())
        assertTrue(dao.observeCategoryCounts().first().isEmpty())
        assertEquals(0, dao.observeCount().first())
        val trashed = dao.observeTrash().first().single()
        assertEquals(42L, trashed.post.trashedAt)
        assertEquals("$id/0.jpg", trashed.media.single().localPath)
        assertEquals(10L, vault.storage(tmp.newFile()).images)

        vault.restore(id)
        assertFalse(vault.purge(id))
        assertTrue(file.exists())
        assertTrue(dao.observeTrash().first().isEmpty())
        assertEquals(original.copy(id = id), dao.search("marea").single())
        assertEquals(link, dao.observeTagLinks().first().single())
        assertEquals(cat, dao.observeCategoryCounts().first().single().categoryId)
    }

    @Test fun purging_only_removes_the_selected_trashed_post() = runTest {
        val id = dao.insertOrGetId(post("https://example.com/1", archived = true))
        val other = dao.insertOrGetId(post("https://example.com/2"))
        val file = File(mediaRoot, "$id/0.jpg").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }
        vault.trash(id)
        vault.trash(other)
        assertEquals(0, dao.observeArchivedCount().first())
        assertTrue(dao.uncategorizedIds().isEmpty())
        assertTrue(vault.purge(id))
        assertFalse(file.exists())
        assertNull(dao.getIncludingTrash(id))
        assertEquals(other, dao.observeTrash().first().single().post.id)
    }

    @Test fun trashed_pending_post_can_be_retried_after_restore() = runTest {
        val id = dao.insertOrGetId(post("https://example.com/1").copy(status = SaveStatus.PENDING))
        vault.trash(id)
        vault.restore(id)
        assertEquals(SaveStatus.FAILED, dao.getById(id)!!.status)
        assertEquals(com.d4vram.feedvault.save.REASON_PAUSED, dao.getById(id)!!.failureReason)
    }

    @Test fun delete_removes_row_and_files() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        val folder = File(mediaRoot, id.toString()).apply { mkdirs() }
        File(folder, "0.jpg").writeBytes(ByteArray(10))
        assertEquals(10L, vault.mediaBytes(id))
        assertEquals(10L, vault.totalMediaBytes())
        vault.delete(id)
        assertNull(dao.getById(id))
        assertFalse(folder.exists())
    }

    @Test fun observe_with_media_emits_null_after_delete() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        assertEquals(id, dao.observeWithMedia(id).first()!!.post.id)
        vault.delete(id)
        assertNull(dao.observeWithMedia(id).first())
    }

    @Test fun tags_for_post() = runTest {
        val id = dao.insertOrGetId(post("https://a.com/1"))
        db.openHelper.writableDatabase.execSQL("INSERT INTO Tag (id, name) VALUES (1, 'b'), (2, 'a')")
        db.openHelper.writableDatabase.execSQL("INSERT INTO PostTagCrossRef (postId, tagId) VALUES ($id, 1), ($id, 2)")
        assertEquals(listOf("a", "b"), dao.observeTagsFor(id).first().map { it.name })
        assertEquals(2, dao.observeTagLinks().first().size)
    }
}
